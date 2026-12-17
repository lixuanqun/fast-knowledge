package com.fk.next.server.adapter;

import com.fk.next.server.agent.AgentSessionManager;
import com.fk.next.server.port.AgentPort;
import com.fk.next.server.port.AgentPort.AgentStreamEvent.Type;
import com.fk.next.server.tool.CitationBridge;
import com.fk.next.server.admin.LlmTraceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.state.AgentStateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AgentPort 的 AgentScope 实现——产品内唯一 import 框架的层。
 * 事件流经 AgentSessionManager（F1 会话映射 + F4 实例隔离）。
 */
public class AgentscopeAgentAdapter implements AgentPort {

    private static final Logger log = LoggerFactory.getLogger(AgentscopeAgentAdapter.class);

    private final AgentSessionManager sessions;
    private final AgentStateStore stateStore;
    private final CitationBridge citations;
    private final com.fk.next.server.admin.LlmTraceService trace;
    /** refs 事件序列化(Boot 4 下不依赖容器 ObjectMapper Bean,适配器自持) */
    private final ObjectMapper json = new ObjectMapper();
    /** 会话级挂起确认：confirmId → 框架确认事件（挂起态在内存，恢复走 metadata 注入） */
    private final Map<String, PendingConfirm> pendingConfirms = new ConcurrentHashMap<>();

    public AgentscopeAgentAdapter(AgentSessionManager sessions, AgentStateStore stateStore,
                                  CitationBridge citations, com.fk.next.server.admin.LlmTraceService trace) {
        this.sessions = sessions;
        this.stateStore = stateStore;
        this.citations = citations;
        this.trace = trace;
    }

    @Override
    public RunHandle ask(String sessionId, String question, EventSink sink) {
        String runId = "run-" + UUID.randomUUID();
        ReActAgent agent = sessions.forSession(sessionId);
        AtomicBoolean cancelled = new AtomicBoolean(false);

        sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.RUN_STARTED, runId, null, null, null, null, null));

        agent.streamEvents(List.of(
                        Msg.builder().role(MsgRole.USER).textContent(question).build()))
                .subscribe(
                        ev -> {
                            if (cancelled.get()) {
                                return;
                            }
                            if (ev instanceof RequireUserConfirmEvent confirm) {
                                String confirmId = "cfm-" + UUID.randomUUID();
                                pendingConfirms.put(sessionId, new PendingConfirm(confirmId, confirm));
                                sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.CONFIRM_REQUIRED, runId, null,
                                        null, null, null,
                                        new ConfirmRequest(confirmId, firstTool(confirm),
                                                confirm.getToolCalls().stream()
                                                        .map(t -> new ToolCallInfo(t.getId(), t.getName(),
                                                                String.valueOf(t.getInput()), null))
                                                        .toList())));
                            } else if (ev instanceof TextBlockDeltaEvent d) {
                                sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.TEXT_DELTA, runId,
                                        d.getReplyId(), d.getDelta(), null, null, null));
                            } else if (ev instanceof ToolCallStartEvent tcs) {
                                // M1-D 引用链路:工具调用开始(前端显示"检索知识库…")
                                sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.TOOL_CALL_STARTED, runId,
                                        null, null, null,
                                        new ToolCallInfo(tcs.getToolCallId(), tcs.getToolCallName(), null, null), null));
                            } else if (ev instanceof AgentResultEvent r) {
                                sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.TEXT_DONE, runId, null,
                                        null, r.getResult().getTextContent(), null, null));
                            }
                            // TOOL_* 事件:M1-D 起接线(引用链路载体)
                        },
                        err -> {
                            log.error("[sid={}] run {} error", sessionId, runId, err);
                            sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.RUN_ERROR, runId, null,
                                    null, String.valueOf(err.getMessage()), null, null));
                        },
                        () -> {
                            // M1-D/M1-H 引用链路:run 结束前出栈本会话工具命中+Agentic 步骤 → refs 事件
                            Map<String, Object> payload = citations.take(sessionId);
                            boolean hasHits = payload.get("hits") instanceof List<?> l && !l.isEmpty();
                            boolean hasSteps = payload.get("steps") instanceof List<?> s && !s.isEmpty();
                            if (hasHits || hasSteps) {
                                try {
                                    sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.REFS, runId,
                                            null, null, json.writeValueAsString(payload), null, null));
                                } catch (Exception e) {
                                    log.warn("[sid={}] refs serialize failed", sessionId, e);
                                }
                            }
                            sink.onEvent(new AgentStreamEvent(AgentPort.AgentStreamEvent.Type.RUN_FINISHED, runId, null,
                                    null, null, null, null));
                        });

        return () -> {
            cancelled.set(true);
            agent.interrupt();
        };
    }

    @Override
    public void resumeConfirm(String sessionId, String confirmId, boolean approved) {
        PendingConfirm pending = pendingConfirms.remove(sessionId);
        if (pending == null || !pending.confirmId().equals(confirmId)) {
            throw new IllegalStateException("no pending confirm " + confirmId + " for session " + sessionId);
        }
        // spike 验证的恢复路径：metadata 注入 ConfirmResult
        ConfirmResult result = new ConfirmResult(approved, pending.event().getToolCalls().get(0));
        Msg resume = Msg.builder()
                .role(MsgRole.USER)
                .textContent(approved ? "[已确认，请继续]" : "[已拒绝，不要执行]")
                .metadata(Map.of("agentscope_confirm_results", List.of(result)))
                .build();
        sessions.forSession(sessionId).streamEvents(List.of(resume))
                .blockLast(java.time.Duration.ofMinutes(3));
    }

    @Override
    public boolean hasSessionState(String sessionId) {
        return stateStore.exists("kb-assistant", sessionId);
    }

    @Override
    public void closeSession(String sessionId) {
        sessions.closeSession(sessionId);
    }

    @Override
    public String runBlocking(String sessionId, String prompt) {
        String scene = sceneOf(sessionId);
        trace.checkQuota(scene); // M1-L 月度配额护栏
        long t0 = System.currentTimeMillis();
        ReActAgent agent = sessions.forSession(sessionId);
        StringBuilder text = new StringBuilder();
        try {
            agent.streamEvents(List.of(Msg.builder().role(MsgRole.USER).textContent(prompt).build()))
                    .doOnNext(ev -> {
                        if (ev instanceof TextBlockDeltaEvent d && d.getDelta() != null) {
                            text.append(d.getDelta());
                        }
                    })
                    .blockLast(java.time.Duration.ofMinutes(3));
        } finally {
            sessions.closeSession(sessionId);
            trace.record(scene, null, System.currentTimeMillis() - t0,
                    LlmTraceService.estimateTokens(prompt), LlmTraceService.estimateTokens(text.toString()),
                    sessionId);
        }
        return text.toString().strip();
    }

    /** sessionId 命名空间 → trace scene(M1-L 用量分场景) */
    private String sceneOf(String sessionId) {
        if (sessionId == null) return "generic";
        if (sessionId.startsWith("draft-")) return "draft";
        if (sessionId.startsWith("verify-")) return "verify";
        if (sessionId.startsWith("work-agentic")) return "agentic";
        if (sessionId.startsWith("work-rerank")) return "rerank";
        if (sessionId.startsWith("work-research")) return "research";
        if (sessionId.startsWith("work-kg")) return "kg";
        if (sessionId.startsWith("eval-judge")) return "judge";
        if (sessionId.startsWith("work-")) return "work";
        return "generic";
    }

    private String firstTool(RequireUserConfirmEvent confirm) {
        return confirm.getToolCalls().isEmpty() ? "?" : confirm.getToolCalls().get(0).getName();
    }

    private record PendingConfirm(String confirmId, RequireUserConfirmEvent event) {}
}

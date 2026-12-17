package com.fk.next.server.web;

import com.fk.next.server.port.AgentPort;
import com.fk.next.server.qa.QaSessionRepository;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M0 问答入口：SSE 流式（事件模型与 AG-UI 对齐，前端消费同一套语义）。
 *
 * /api/qa/ask          流式问答（sessionId 由客户端生成/携带）
 * /api/qa/confirm/{id} HITL 裁决
 * /api/qa/session/{id} 会话运行态探测（断点恢复）
 *
 * C2：run_finished 时问答历史落 fk_qa_session（产品语义状态 source of truth）。
 */
@RestController
@RequestMapping("/api/qa")
public class QaController {

    private final AgentPort agentPort;
    private final QaSessionRepository history;
    private final com.fk.next.server.space.SessionSpaceRegistry sessionSpaces;
    private final com.fk.next.server.search.SemanticCache semanticCache;
    private final com.fk.next.server.admin.LlmTraceService llmTrace;
    private final com.fk.next.server.qa.SessionCompressor compressor;

    /** 进行中的问答（sessionId → question），run_finished 时落库 */
    private final Map<String, String> inFlight = new ConcurrentHashMap<>();

    public QaController(AgentPort agentPort, QaSessionRepository history,
                        com.fk.next.server.space.SessionSpaceRegistry sessionSpaces,
                        com.fk.next.server.search.SemanticCache semanticCache,
                        com.fk.next.server.admin.LlmTraceService llmTrace,
                        com.fk.next.server.qa.SessionCompressor compressor) {
        this.agentPort = agentPort;
        this.history = history;
        this.sessionSpaces = sessionSpaces;
        this.semanticCache = semanticCache;
        this.llmTrace = llmTrace;
        this.compressor = compressor;
    }

    @PostMapping(value = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> ask(@RequestBody Map<String, String> body) {
        String sessionId = body.getOrDefault("sessionId", "default");
        String question = body.getOrDefault("q", "");
        String spaceId = body.getOrDefault("spaceId", "default");
        sessionSpaces.bind(sessionId, spaceId); // M1-E 会话空间绑定(检索权限内嵌)
        inFlight.put(sessionId, question);

        // M1-H 语义缓存:命中直接回放答案(热查询 <1ms),跳过 agent
        String cached = semanticCache.get(spaceId, question);
        if (cached != null) {
            return Flux.just(
                    SseProtocol.event("cache_hit", null, Map.of("spaceId", spaceId)),
                    "\n[RESULT] " + cached,
                    SseProtocol.event("run_finished", "cache", null));
        }

        // M1-L 配额护栏:超限拒绝本次问答
        try {
            llmTrace.checkQuota("qa");
        } catch (com.fk.next.server.admin.LlmTraceService.QuotaExceeded qe) {
            return Flux.just("ERROR: " + qe.getMessage(), SseProtocol.event("run_finished", "quota", null));
        }
        long t0 = System.currentTimeMillis();

        // M2-G F2 上下文压缩:超轮次阈值则摘要轮转,框架会话 id 换代,摘要前缀注入
        com.fk.next.server.qa.SessionCompressor.SessionRef ref = compressor.resolve(sessionId, question);
        String agentQuestion = ref.contextPrefix() + question;

        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        StringBuilder answer = new StringBuilder();
        StringBuilder refs = new StringBuilder();
        AgentPort.RunHandle handle = agentPort.ask(ref.frameworkSessionId(), agentQuestion, event -> {
            String payload = render(event);
            if (payload != null) {
                sink.tryEmitNext(payload);
            }
            if (event.type() == AgentPort.AgentStreamEvent.Type.REFS && event.text() != null) {
                refs.setLength(0);
                refs.append(event.text()); // M1-D 引用落库(C2 refs_json 字段启用)
            }
            if (event.type() == AgentPort.AgentStreamEvent.Type.TEXT_DONE && event.text() != null) {
                answer.setLength(0);
                answer.append(event.text());
            }
            if (event.type() == AgentPort.AgentStreamEvent.Type.RUN_FINISHED) {
                history.record(sessionId, question, answer.toString(),
                        refs.length() == 0 ? null : refs.toString());
                semanticCache.put(spaceId, question, answer.toString()); // M1-H 语义缓存回填
                llmTrace.record("qa", null, System.currentTimeMillis() - t0,
                        com.fk.next.server.admin.LlmTraceService.estimateTokens(question),
                        com.fk.next.server.admin.LlmTraceService.estimateTokens(answer.toString()),
                        sessionId); // M1-L trace
                inFlight.remove(sessionId);
            }
            if (event.type() == AgentPort.AgentStreamEvent.Type.RUN_FINISHED
                    || event.type() == AgentPort.AgentStreamEvent.Type.RUN_ERROR) {
                sink.tryEmitComplete();
            }
        });
        // 客户端断开即取消（M0 简化：SSE 取消传播由容器层处理）
        return sink.asFlux();
    }

    @PostMapping("/confirm/{confirmId}")
    public Map<String, Object> confirm(@PathVariable String confirmId,
                                       @RequestBody Map<String, String> body) {
        String sessionId = body.getOrDefault("sessionId", "default");
        boolean approved = Boolean.parseBoolean(body.getOrDefault("approved", "false"));
        agentPort.resumeConfirm(sessionId, confirmId, approved);
        return Map.of("ok", true, "confirmId", confirmId, "approved", approved);
    }

    @GetMapping("/session/{sessionId}")
    public Map<String, Object> session(@PathVariable String sessionId) {
        return Map.of("sessionId", sessionId,
                "hasState", agentPort.hasSessionState(compressor.effectiveSessionId(sessionId)));
    }

    /** 事件 → SSE 行（协议提取至 SseProtocol，问答/起草两流复用） */
    private String render(AgentPort.AgentStreamEvent ev) {
        return SseProtocol.render(ev);
    }
}

package com.fk.spike.agentscope.port;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AgentPort 的 AgentScope 实现（产品内唯一允许 import 框架的层）。
 * 产品代码只见 AgentPort/PortEvent——C1 防腐层的最小落地。
 */
public class AgentscopeAgentAdapter implements AgentPort {

    private final ReActAgent agent;
    private final Map<String, RequireUserConfirmEvent> pendingConfirms = new ConcurrentHashMap<>();

    public AgentscopeAgentAdapter(ReActAgent agent) {
        this.agent = agent;
    }

    @Override
    public void ask(String sessionId, String question, java.util.function.Consumer<PortEvent> callback) {
        agent.streamEvents(List.of(
                        Msg.builder().role(MsgRole.USER).textContent(question).build()))
                .doOnNext(ev -> {
                    if (ev instanceof RequireUserConfirmEvent c) {
                        pendingConfirms.put(sessionId, c);
                        callback.accept(new PortEvent("CONFIRM_REQUIRED", null, null));
                    } else if (ev instanceof TextBlockDeltaEvent d) {
                        callback.accept(new PortEvent("DELTA", d.getDelta(), null));
                    } else if (ev instanceof AgentResultEvent r) {
                        callback.accept(new PortEvent("RESULT", null, r.getResult().getTextContent()));
                    }
                })
                .blockLast(java.time.Duration.ofMinutes(3));
    }

    @Override
    public void resumeWithConfirm(String sessionId, boolean approved) {
        RequireUserConfirmEvent confirm = pendingConfirms.remove(sessionId);
        if (confirm == null) {
            throw new IllegalStateException("no pending confirm for session " + sessionId);
        }
        ConfirmResult result = new ConfirmResult(approved, confirm.getToolCalls().get(0));
        Msg resume = Msg.builder()
                .role(MsgRole.USER)
                .textContent(approved ? "[已确认]" : "[已拒绝]")
                .metadata(Map.of("agentscope_confirm_results", List.of(result)))
                .build();
        agent.streamEvents(List.of(resume)).blockLast(java.time.Duration.ofMinutes(3));
    }
}

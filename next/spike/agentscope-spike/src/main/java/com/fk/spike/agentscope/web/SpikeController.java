package com.fk.spike.agentscope.web;

import com.fk.spike.agentscope.tools.KnowledgeTools;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.tool.Toolkit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Spike#1 / #2 驱动端点。
 *
 * #1  POST /spike/ask        — 流式问答（SSE），验证 ReActAgent 工具调用与事件流
 * #2  POST /spike/ask?survive=xxx — 同一 sessionId 重复调用：进程重启后携带相同
 *     sessionId 再调，验证 JdbcAgentStateStore 恢复会话记忆（"你还记得我上一问吗"）
 */
@RestController
@RequestMapping("/spike")
public class SpikeController {

    private static final Logger log = LoggerFactory.getLogger(SpikeController.class);

    private final ReActAgent agent;

    public SpikeController(@org.springframework.beans.factory.annotation.Qualifier("spikeAgent") ReActAgent agent) {
        this.agent = agent;
    }

    /**
     * Spike#1：流式问答。事件序列打印到日志，SSE 以纯文本增量推送。
     * 会话固定用户 spike-user；sessionId 可由客户端指定（供 #2 复用）。
     */
    @PostMapping(value = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> ask(@RequestBody Map<String, String> body,
                            @RequestParam(name = "sessionId", required = false) String sessionId) {
        String question = body.getOrDefault("q", "A 类设备的检修周期是多少？");
        String sid = (sessionId == null || sessionId.isBlank()) ? UUID.randomUUID().toString() : sessionId;

        Msg userMsg = Msg.builder()
                .role(MsgRole.USER)
                .textContent(question)
                .build();

        RuntimeContext ctx = RuntimeContext.empty(); // sessionId 由 agent defaultSessionId 或 state key 决定

        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();

        agent.streamEvents(List.of(userMsg))
                .subscribe(
                        ev -> {
                            String line = describe(ev);
                            if (line != null) {
                                log.info("[sid={}] {}", sid, line);
                                sink.tryEmitNext(line);
                            }
                        },
                        err -> {
                            log.error("[sid={}] stream error", sid, err);
                            sink.tryEmitNext("ERROR: " + err.getMessage());
                            sink.tryEmitComplete();
                        },
                        () -> sink.tryEmitComplete());

        return sink.asFlux();
    }

    private String describe(AgentEvent ev) {
        if (ev instanceof TextBlockDeltaEvent d) {
            return d.getDelta();
        }
        if (ev instanceof AgentResultEvent r) {
            return "\n[RESULT] " + r.getResult().getTextContent();
        }
        // 其余事件（工具调用开始/结束、模型调用等）在日志层已由 io.agentscope DEBUG 覆盖
        return null;
    }
}

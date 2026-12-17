package com.fk.spike.agentscope.web;

import com.fk.spike.agentscope.tools.DangerousTools;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.tool.Toolkit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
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
import java.util.concurrent.atomic.AtomicReference;

/**
 * Spike#4：HITL 审批流（单实例）。
 *
 * 流程：请求删除 → kb_delete 被 ASK 规则拦截 → RequireUserConfirmEvent 挂起
 * → 本 controller 模拟"用户点同意" → 同一 agent 再次 call，Msg.metadata 带
 * agentscope_confirm_results=[ConfirmResult(confirmed=true, toolCall)]
 * → 恢复执行并返回删除结果。
 */
@RestController
@RequestMapping("/spike/hitl")
public class HitlController {

    private static final Logger log = LoggerFactory.getLogger(HitlController.class);

    private final io.agentscope.core.ReActAgent agent;

    public HitlController(@org.springframework.beans.factory.annotation.Qualifier("spikeAgent") ReActAgent agent) {
        this.agent = agent;
    }

    @PostMapping(value = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> ask(@RequestBody Map<String, String> body,
                            @RequestParam(name = "approve", defaultValue = "true") boolean approve) {
        String question = body.getOrDefault("q", "请删除 chunk-001 这个知识块");
        String sid = "hitl-" + UUID.randomUUID();

        Msg userMsg = Msg.builder()
                .role(MsgRole.USER)
                .textContent(question)
                .build();

        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        AtomicReference<RequireUserConfirmEvent> confirmRef = new AtomicReference<>();

        // 第一轮：应触发 RequireUserConfirmEvent 挂起
        agent.streamEvents(List.of(userMsg))
                .doOnNext(ev -> {
                    if (ev instanceof RequireUserConfirmEvent confirm) {
                        confirmRef.set(confirm);
                        String info = "[CONFIRM_REQUIRED] tool=" + confirm.getToolCalls().stream()
                                .map(t -> t.getName()).findFirst().orElse("?")
                                + " replyId=" + confirm.getReplyId();
                        log.info("[sid={}] {}", sid, info);
                        sink.tryEmitNext(info);
                    } else if (ev instanceof TextBlockDeltaEvent d) {
                        sink.tryEmitNext(d.getDelta());
                    } else if (ev instanceof AgentResultEvent r) {
                        sink.tryEmitNext("\n[ROUND1_RESULT] " + r.getResult().getTextContent());
                    }
                })
                .doOnError(e -> {
                    log.error("[sid={}] round1 error", sid, e);
                    sink.tryEmitNext("ERROR: " + e.getMessage());
                })
                .subscribe();

        // 观察挂起：确认事件到达后模拟审批（异步延迟 2 秒模拟用户点击）
        // 第二轮：带 ConfirmResult metadata 再 call，恢复执行
        Flux<String> resumeRound = Flux.defer(() -> {
            RequireUserConfirmEvent confirm = confirmRef.get();
            if (confirm == null) {
                return Flux.just("\n[NO_CONFIRM_EVENT] 第一轮未触发确认事件（可能模型直接回答了）");
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            ConfirmResult result = new ConfirmResult(approve, confirm.getToolCalls().get(0));
            Msg resumeMsg = Msg.builder()
                    .role(MsgRole.USER)
                    .textContent(approve ? "[已确认，请继续执行]" : "[已拒绝，不要执行]")
                    .metadata(Map.of("agentscope_confirm_results", List.of(result)))
                    .build();
            log.info("[sid={}] resuming with ConfirmResult(approve={})", sid, approve);

            return agent.streamEvents(List.of(resumeMsg))
                    .filter(ev -> ev instanceof TextBlockDeltaEvent || ev instanceof AgentResultEvent)
                    .map(ev -> ev instanceof TextBlockDeltaEvent d
                            ? d.getDelta()
                            : "\n[FINAL_RESULT] " + ((AgentResultEvent) ev).getResult().getTextContent());
        });

        return Flux.concat(sink.asFlux().takeUntil(s -> s.startsWith("\n[ROUND1_RESULT]")), resumeRound);
    }
}

package com.fk.spike.agentscope.mcp;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.event.AgentResultEvent;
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
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.List;
import java.util.Map;

/**
 * Spike#5 client 侧：通过 AgentScope McpClientBuilder（Streamable HTTP）连
 * 自建 MCP server，把远端 kb_search 注册为本地工具，验证 agent 能用远端工具回答。
 */
@RestController
@RequestMapping("/spike/mcp")
public class McpClientController {

    private static final Logger log = LoggerFactory.getLogger(McpClientController.class);

    private final io.agentscope.core.ReActAgent mcpProxyAgent;

    public McpClientController(io.agentscope.core.ReActAgent mcpProxyAgent) {
        this.mcpProxyAgent = mcpProxyAgent;
    }

    /**
     * Spike#5 workaround 路线：本地 @Tool（McpProxyTool）内嵌官方 MCP SDK
     * client 直连自建 server。验证 MCP client 消费路线可用性。
     */
    @PostMapping(value = "/ask-proxy", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> askProxy(@RequestBody Map<String, String> body) {
        String question = body.getOrDefault("q", "A 类设备检修周期是多少？用远端工具查");

        Msg userMsg = Msg.builder().role(MsgRole.USER).textContent(question).build();
        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();

        mcpProxyAgent.streamEvents(List.of(userMsg))
                .subscribe(
                        ev -> {
                            if (ev instanceof TextBlockDeltaEvent d) {
                                sink.tryEmitNext(d.getDelta());
                            } else if (ev instanceof AgentResultEvent r) {
                                sink.tryEmitNext("\n[RESULT] " + r.getResult().getTextContent());
                                sink.tryEmitComplete();
                            }
                        },
                        err -> {
                            sink.tryEmitNext("ERROR: " + err.getMessage());
                            sink.tryEmitComplete();
                        });

        return sink.asFlux();
    }
}

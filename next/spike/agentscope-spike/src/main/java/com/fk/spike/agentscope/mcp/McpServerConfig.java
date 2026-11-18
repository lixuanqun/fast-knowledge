package com.fk.spike.agentscope.mcp;

import io.modelcontextprotocol.server.McpAsyncServer;
import io.modelcontextprotocol.server.McpAsyncServerExchange;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Spike#5：用官方 MCP Java SDK（0.17.2，随 agentscope 依赖树引入）自建
 * Streamable HTTP MCP Server，把 kb_search 暴露为远程工具。
 *
 * 这正是选型文档 C3 的形态：MCP Server 与 agent 框架解耦的独立薄层，
 * 换框架不作废。端点挂 /mcp（servlet 注册）。
 */
@Configuration
public class McpServerConfig {

    @Bean
    public HttpServletStreamableServerTransportProvider mcpTransportProvider() {
        return HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint("/mcp")
                .build();
    }

    @Bean
    public McpAsyncServer mcpServer(HttpServletStreamableServerTransportProvider transport) {
        McpSchema.Tool searchTool = McpSchema.Tool.builder()
                .name("kb_search")
                .description("在知识库中检索与查询相关的知识块，返回带引用 id 的文本片段")
                .inputSchema(new McpSchema.JsonSchema(
                        "https://json-schema.org/draft/2020-12/schema",
                        Map.of("type", "object",
                                "properties", Map.of("query", Map.of("type", "string", "description", "检索问题")),
                                "required", List.of("query")),
                        null, null, null, null))
                .build();

        McpServerFeatures.AsyncToolSpecification toolSpec =
                new McpServerFeatures.AsyncToolSpecification(searchTool,
                        (McpAsyncServerExchange exchange, Map<String, Object> args) -> handleSearch(args));

        return McpServer.async(transport)
                .serverInfo("fk-knowledge-spike", "0.0.1")
                .tools(List.of(toolSpec))
                .build();
    }

    private Mono<McpSchema.CallToolResult> handleSearch(Map<String, Object> args) {
        String query = String.valueOf(args.getOrDefault("query", ""));
        String payload = "{\"hits\":[{\"chunkId\":\"chunk-mcp-001\",\"source\":\"MCP server stub\",\"text\":\"关于 "
                + query + " 的桩答案：A 类设备检修周期为每 4 个月一次。\"}]}";
        return Mono.just(new McpSchema.CallToolResult(
                List.of(new McpSchema.TextContent(payload)), false));
    }

    @Bean
    public ServletRegistrationBean<jakarta.servlet.http.HttpServlet> mcpServlet(
            HttpServletStreamableServerTransportProvider transport) {
        // Provider 本身就是 HttpServlet，直接注册
        return new ServletRegistrationBean<>(transport, "/mcp");
    }
}

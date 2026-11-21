package com.fk.next.server.mcp;

import com.fk.next.server.page.PageRepository;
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
import java.util.Optional;

/**
 * C3：MCP Server 自建层（官方 MCP Java SDK，与 Agent 框架解耦——
 * 换框架不作废；spike 已验证 Streamable HTTP 全通）。
 *
 * 工具面（"知识库即服务"，外部 Agent/Copilot 的接入门）：
 *  - kb_search    关键词检索页面（M1 换混合检索）
 *  - fetch_page   拉取页面全文（markdown）
 */
@Configuration
public class McpServerConfig {

    private final PageRepository pages;

    public McpServerConfig(PageRepository pages) {
        this.pages = pages;
    }

    @Bean
    public HttpServletStreamableServerTransportProvider mcpTransportProvider() {
        return HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint("/mcp")
                .build();
    }

    @Bean
    public McpAsyncServer fkMcpServer(HttpServletStreamableServerTransportProvider transport) {
        McpSchema.Tool searchTool = McpSchema.Tool.builder()
                .name("kb_search")
                .description("在知识库中按关键词检索页面，返回页面 id 与标题列表")
                .inputSchema(schemaWithString("keyword", "检索关键词（匹配标题）"))
                .build();

        McpSchema.Tool fetchTool = McpSchema.Tool.builder()
                .name("fetch_page")
                .description("按页面 id 拉取页面全文（markdown）")
                .inputSchema(schemaWithString("pageId", "页面 id，来自 kb_search"))
                .build();

        return McpServer.async(transport)
                .serverInfo("fk-knowledge-server", "0.1.0")
                .tools(List.of(
                        new McpServerFeatures.AsyncToolSpecification(searchTool,
                                (McpAsyncServerExchange ex, Map<String, Object> args) -> search(args)),
                        new McpServerFeatures.AsyncToolSpecification(fetchTool,
                                (McpAsyncServerExchange ex, Map<String, Object> args) -> fetch(args))))
                .build();
    }

    private Mono<McpSchema.CallToolResult> search(Map<String, Object> args) {
        String keyword = String.valueOf(args.getOrDefault("keyword", ""));
        List<Map<String, Object>> hits = pages.listBySpace("default").stream()
                .filter(p -> p.title().contains(keyword))
                .map(p -> Map.<String, Object>of("pageId", p.id(), "title", p.title()))
                .toList();
        return text(hits.isEmpty()
                ? "{\"hits\":[]}"
                : "{\"hits\":" + toJsonArray(hits) + "}");
    }

    private Mono<McpSchema.CallToolResult> fetch(Map<String, Object> args) {
        String pageId = String.valueOf(args.getOrDefault("pageId", ""));
        Optional<PageRepository.Page> page = pages.findById(pageId);
        return text(page.map(p -> "{\"pageId\":\"" + p.id() + "\",\"title\":\"" + escape(p.title())
                        + "\",\"markdown\":" + quote(escape(p.contentMd() == null ? "" : p.contentMd())) + "}")
                .orElse("{\"error\":\"page not found: " + escape(pageId) + "\"}"));
    }

    private Mono<McpSchema.CallToolResult> text(String json) {
        return Mono.just(new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(json)), false));
    }

    private McpSchema.JsonSchema schemaWithString(String prop, String desc) {
        return new McpSchema.JsonSchema(
                "https://json-schema.org/draft/2020-12/schema",
                Map.of("type", "object",
                        "properties", Map.of(prop, Map.of("type", "string", "description", desc)),
                        "required", List.of(prop)),
                null, null, null, null);
    }

    /** M0 极简序列化（中文场景未做 unicode 转义，JSON 字符串引号转义足够） */
    private String toJsonArray(List<Map<String, Object>> items) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> it = items.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"pageId\":\"").append(escape(String.valueOf(it.get("pageId"))))
                    .append("\",\"title\":\"").append(escape(String.valueOf(it.get("title")))).append("\"}");
        }
        return sb.append(']').toString();
    }

    private String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "").replace("\t", "\\t");
    }

    private String quote(String s) {
        return "\"" + s + "\"";
    }

    @Bean
    public ServletRegistrationBean<HttpServletStreamableServerTransportProvider> mcpServlet(
            HttpServletStreamableServerTransportProvider transport) {
        // Provider 本身就是 HttpServlet（spike 验证的注册形态）
        return new ServletRegistrationBean<>(transport, "/mcp");
    }
}

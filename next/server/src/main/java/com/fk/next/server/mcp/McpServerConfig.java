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
 *  - agent_run    运行自定义 agent（M2-E Skills 的传输层：流程知识封装为 Skill，MCP 负责传输）
 */
@Configuration
public class McpServerConfig {

    private final PageRepository pages;
    private final com.fk.next.server.agentw.AgentWorkbenchRepository agents;
    private final com.fk.next.server.port.AgentPort agentPort;

    public McpServerConfig(PageRepository pages,
                           com.fk.next.server.agentw.AgentWorkbenchRepository agents,
                           com.fk.next.server.port.AgentPort agentPort) {
        this.pages = pages;
        this.agents = agents;
        this.agentPort = agentPort;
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

        McpSchema.Tool agentTool = McpSchema.Tool.builder()
                .name("agent_run")
                .description("运行 Kive 自定义 agent（Skills 传输层）。name 为工作台中的 agent 名。")
                .inputSchema(new McpSchema.JsonSchema(
                        "https://json-schema.org/draft/2020-12/schema",
                        Map.of("type", "object",
                                "properties", Map.of(
                                        "name", Map.of("type", "string", "description", "agent 名称"),
                                        "input", Map.of("type", "string", "description", "任务输入")),
                                "required", List.of("name", "input")),
                        null, null, null, null))
                .build();

        return McpServer.async(transport)
                .serverInfo("fk-knowledge-server", "0.1.0")
                .tools(List.of(
                        new McpServerFeatures.AsyncToolSpecification(searchTool,
                                (McpAsyncServerExchange ex, Map<String, Object> args) -> search(args)),
                        new McpServerFeatures.AsyncToolSpecification(fetchTool,
                                (McpAsyncServerExchange ex, Map<String, Object> args) -> fetch(args)),
                        new McpServerFeatures.AsyncToolSpecification(agentTool,
                                (McpAsyncServerExchange ex, Map<String, Object> args) -> agentRun(args))))
                .build();
    }

    private Mono<McpSchema.CallToolResult> agentRun(Map<String, Object> args) {
        String name = String.valueOf(args.getOrDefault("name", ""));
        String input = String.valueOf(args.getOrDefault("input", ""));
        Map<String, Object> agent = agents.findByName(name);
        if (agent == null || ((Number) agent.get("enabled")).intValue() != 1) {
            return text("{\"error\":\"agent not found/enabled: " + escape(name) + "\"}");
        }
        String out = agentPort.runBlocking("custom-" + name + "-mcp-" + System.nanoTime(), input);
        return text(out == null || out.isBlank() ? "(empty)" : escape(out));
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

package com.fk.spike.agentscope.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema;

/**
 * Spike#5 workaround：本地 @Tool 直接内嵌官方 MCP SDK client 调远端 server。
 *
 * 背景：AgentScope 的 McpTool bridge 在 2.0.5 上发现工具后卡死（spike 实锤，
 * 与 issue #3444 家族吻合）。此包装器证明"框架内消费 MCP server"依然可行：
 * LLM 看到的是普通本地工具，工具体内部走 MCP 协议调用远端。
 * 产品里的含义：MCP client 消费外部工具的路线不被该 bug 阻塞。
 */
public class McpProxyTool {

    private McpSyncClient client;

    public McpProxyTool() {
        // 连接本 spike 自建的 MCP server（Streamable HTTP 端点）。
        // 服务器是同进程的 servlet，应用启动时可能尚未监听 → 懒初始化，
        // 第一次工具调用时再建连接（此时 Web 服务器必然已就绪）。
        this.client = null;
    }

    private synchronized McpSyncClient client() {
        if (this.client == null) {
            McpSyncClient c = McpClient.sync(
                    io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport
                            .builder("http://127.0.0.1:18090")
                            .endpoint("/mcp")
                            .build())
                    .build();
            c.initialize();
            return c;
        }
        return this.client;
    }

    @Tool(
            name = "remote_kb_search",
            description = "通过 MCP 协议调用远端知识库检索服务。返回带引用 id 的文本片段。",
            readOnly = true,
            concurrencySafe = true
    )
    public String remoteKbSearch(
            @ToolParam(name = "query", description = "检索问题") String query
    ) {
        McpSchema.CallToolResult result = client().callTool(
                new McpSchema.CallToolRequest("kb_search", java.util.Map.of("query", query)));
        return result.content().stream()
                .filter(c -> c instanceof McpSchema.TextContent)
                .map(c -> ((McpSchema.TextContent) c).text())
                .findFirst()
                .orElse("no-result");
    }
}

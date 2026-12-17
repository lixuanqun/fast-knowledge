package com.fk.next.server.mcp;

import com.fk.next.server.admin.ConfigService;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * MCP Client(M1-J,F3 workaround 产品化):本地工具内嵌官方 SDK client 消费外部 MCP server。
 * AgentScope McpTool bridge 2.0.5 卡死 bug 未修复前的既定路线(spike 实锤+选型约束 C6 盯防项)。
 *
 * 配置键(管理界面可改):mcp.client.enabled / mcp.client.url(Streamable HTTP 端点)。
 * 懒初始化 + url 变更自动重连;未启用时工具不注册进会话 Toolkit。
 */
@Service
public class McpClientService {

    private static final Logger log = LoggerFactory.getLogger(McpClientService.class);

    private final ConfigService config;
    private volatile McpSyncClient client;
    private volatile String clientUrl = "";

    public McpClientService(ConfigService config) {
        this.config = config;
    }

    public boolean enabled() {
        return "true".equalsIgnoreCase(config.get("mcp.client.enabled"))
                && !config.get("mcp.client.url").isBlank();
    }

    public String url() {
        return config.get("mcp.client.url").strip();
    }

    private synchronized McpSyncClient client() {
        String url = url();
        if (client != null && url.equals(clientUrl)) return client;
        closeQuiet();
        String base = url.replaceAll("/mcp/?$", "");
        client = McpClient.sync(HttpClientStreamableHttpTransport.builder(base)
                        .endpoint("/mcp")
                        .build())
                .build();
        client.initialize();
        clientUrl = url;
        log.info("[mcp-client] connected to {}", url);
        return client;
    }

    private void closeQuiet() {
        if (client != null) {
            try {
                client.close();
            } catch (Exception ignored) {
                // 重连时旧连接关闭失败不阻塞
            }
            client = null;
        }
    }

    /** 远端工具清单(name+description+schema),管理界面连通性测试同用 */
    public List<McpSchema.Tool> listTools() {
        return client().listTools().tools();
    }

    public String callTool(String toolName, Map<String, Object> args) {
        McpSchema.CallToolResult result = client().callTool(new McpSchema.CallToolRequest(toolName, args));
        StringBuilder sb = new StringBuilder();
        for (McpSchema.Content c : result.content()) {
            if (c instanceof McpSchema.TextContent t) sb.append(t.text());
        }
        return sb.length() == 0 ? "(empty result)" : sb.toString();
    }
}

package com.fk.next.server.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.modelcontextprotocol.spec.McpSchema;

import java.util.Map;

/**
 * 每会话 MCP 远程工具(M1-J):mcp_list_tools 发现 + mcp_call_tool 调用。
 * LLM 视角是普通本地工具;内部走 MCP 协议消费外部 server(F3 形态)。
 */
public class McpRemoteTools {

    private final McpClientService clientService;
    private final ObjectMapper json = new ObjectMapper();

    public McpRemoteTools(McpClientService clientService) {
        this.clientService = clientService;
    }

    @Tool(
            name = "mcp_list_tools",
            description = "列出已配置外部 MCP server 提供的工具(名称+说明+参数 schema)。"
                    + "需要调用外部系统能力时先本工具发现。",
            readOnly = true,
            concurrencySafe = true
    )
    public String listTools() {
        try {
            StringBuilder sb = new StringBuilder("{\"tools\":[");
            boolean first = true;
            for (McpSchema.Tool t : clientService.listTools()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("{\"name\":\"").append(esc(t.name()))
                  .append("\",\"description\":\"").append(esc(t.description())).append("\"}");
            }
            return sb.append("]}").toString();
        } catch (Exception e) {
            return "{\"error\":\"" + esc(String.valueOf(e.getMessage())) + "\"}";
        }
    }

    @Tool(
            name = "mcp_call_tool",
            description = "调用外部 MCP server 的指定工具。arguments 为 JSON 对象字符串,键值符合 mcp_list_tools 的 schema。",
            readOnly = true,
            concurrencySafe = true
    )
    public String callTool(
            @ToolParam(name = "tool", description = "远端工具名") String tool,
            @ToolParam(name = "arguments", description = "JSON 对象字符串参数") String arguments
    ) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> args = arguments == null || arguments.isBlank()
                    ? Map.of() : json.readValue(arguments, Map.class);
            return clientService.callTool(tool, args);
        } catch (Exception e) {
            return "{\"error\":\"" + esc(String.valueOf(e.getMessage())) + "\"}";
        }
    }

    private String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}

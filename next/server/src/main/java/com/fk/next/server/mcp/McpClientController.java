package com.fk.next.server.mcp;

import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP Client 管理端点(M1-J):GET /api/mcp/client/tools —— 连通性测试+远端工具发现(系统 ADMIN)。
 * 设置页「测试 MCP 连接」按钮同用。
 */
@RestController
@RequestMapping("/api/mcp/client")
public class McpClientController {

    private final McpClientService clientService;

    public McpClientController(McpClientService clientService) {
        this.clientService = clientService;
    }

    @GetMapping("/tools")
    public Map<String, Object> tools(HttpServletRequest request) {
        if (!"ADMIN".equals(String.valueOf(request.getAttribute("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "system ADMIN required");
        }
        if (!clientService.enabled()) {
            return Map.of("ok", false, "error", "MCP client 未启用(配置 mcp.client.enabled/url)");
        }
        try {
            List<Map<String, Object>> tools = new ArrayList<>();
            for (McpSchema.Tool t : clientService.listTools()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", t.name());
                m.put("description", t.description());
                tools.add(m);
            }
            return Map.of("ok", true, "url", clientService.url(), "tools", tools);
        } catch (Exception e) {
            return Map.of("ok", false, "url", clientService.url(), "error", String.valueOf(e.getMessage()));
        }
    }
}

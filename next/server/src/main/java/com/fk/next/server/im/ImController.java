package com.fk.next.server.im;

import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.port.AgentPort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * IM 机器人回调(M3-A 知识即服务:企业微信/钉钉/飞书入口的统一适配面)。
 *
 * 通用契约:POST /api/im/callback {platform, userId, text} → {reply}。
 * 各平台的签名校验/消息体解析/被动回复分段限流为平台适配层(部署时按企业凭证配置),
 * 本端点提供"平台无关的问答内核":会话隔离(im-{platform}-{userId})+ 检索引用同 QA 主链路。
 * 开关:im.enabled(配置面),关闭时 503。
 */
@RestController
@RequestMapping("/api/im")
public class ImController {

    private final AgentPort agentPort;
    private final ConfigService config;

    public ImController(AgentPort agentPort, ConfigService config) {
        this.agentPort = agentPort;
        this.config = config;
    }

    @PostMapping("/callback")
    public Map<String, Object> callback(@RequestBody Map<String, String> body) {
        if (!"true".equalsIgnoreCase(config.get("im.enabled"))) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "IM 机器人未启用(im.enabled)");
        }
        String platform = body.getOrDefault("platform", "generic");
        String userId = body.getOrDefault("userId", "anon");
        String text = body.getOrDefault("text", "").strip();
        if (text.isEmpty()) return Map.of("reply", "");
        String sessionId = "im-" + platform + "-" + userId;
        String reply = agentPort.runBlocking(sessionId, text);
        return Map.of("reply", reply == null ? "" : reply, "platform", platform);
    }
}

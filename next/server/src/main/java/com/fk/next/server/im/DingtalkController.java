package com.fk.next.server.im;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.port.AgentPort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * 钉钉适配层(M3-A 第二平台):机器人 outgoing 回调——
 *   签名 = base64(HmacSHA256(timestamp + "\n" + appSecret, key=appSecret));头 timestamp/sign;
 *   时间窗 ±1 小时防重放;消息体 JSON {msgtype,text.content,senderStaffId}。
 * 配置键:dingtalk.enabled / dingtalk.app-secret。回复为钉钉 passive JSON(text)。
 */
@RestController
@RequestMapping("/api/im/dingtalk")
public class DingtalkController {

    private static final long WINDOW_MS = 3_600_000;

    private final ConfigService config;
    private final AgentPort agentPort;
    private final ObjectMapper json = new ObjectMapper();

    public DingtalkController(ConfigService config, AgentPort agentPort) {
        this.config = config;
        this.agentPort = agentPort;
    }

    @PostMapping
    public Map<String, Object> callback(@RequestHeader(value = "timestamp", required = false) String timestamp,
                                        @RequestHeader(value = "sign", required = false) String sign,
                                        @RequestBody String body) {
        if (!"true".equalsIgnoreCase(config.get("dingtalk.enabled"))) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "钉钉机器人未启用(dingtalk.enabled)");
        }
        String secret = config.get("dingtalk.app-secret");
        if (secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "钉钉 app-secret 未配置");
        }
        if (timestamp == null || sign == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "missing timestamp/sign headers");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "bad timestamp");
        }
        if (Math.abs(System.currentTimeMillis() - ts) > WINDOW_MS) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "timestamp out of window(重放防护)");
        }
        if (!sign.equals(hmac(timestamp, secret))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "sign mismatch");
        }
        try {
            JsonNode node = json.readTree(body);
            String content = node.path("text").path("content").asText("").strip();
            String sender = node.path("senderStaffId").asText("anon");
            if (content.isEmpty()) return Map.of("msgtype", "text", "text", Map.of("content", "暂只支持文本消息"));
            String reply = agentPort.runBlocking("im-dingtalk-" + sender, content);
            return Map.of("msgtype", "text", "text", Map.of("content", reply == null ? "(无回复)" : reply));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad dingtalk body: " + e.getMessage());
        }
    }

    static String hmac(String timestamp, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] d = mac.doFinal((timestamp + "\n" + secret).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

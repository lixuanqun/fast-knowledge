package com.fk.next.server.im;

import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.port.AgentPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 企业微信适配层(M3-A 平台适配:签名校验 + AES 解密 + 消息体解析 + 加密被动回复)。
 *   GET  /api/im/wecom  URL 验证回调(echostr 解密回显)
 *   POST /api/im/wecom  消息回调:验签 → 解密 → 解析 text → 问答内核 → 加密被动回复
 * 配置键:wecom.enabled / wecom.token / wecom.encoding-aes-key / wecom.corp-id。
 * 与平台无关内核(/api/im/callback)共用 AgentPort 会话隔离(im-wecom-{userId})。
 */
@RestController
@RequestMapping("/api/im/wecom")
public class WecomController {

    private final ConfigService config;
    private final AgentPort agentPort;

    public WecomController(ConfigService config, AgentPort agentPort) {
        this.config = config;
        this.agentPort = agentPort;
    }

    private WecomCrypto crypto() {
        String token = config.get("wecom.token");
        String aesKey = config.get("wecom.encoding-aes-key");
        String corpId = config.get("wecom.corp-id");
        if (token.isBlank() || aesKey.isBlank() || corpId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "企微适配未配置(wecom.token/encoding-aes-key/corp-id)");
        }
        return new WecomCrypto(token, aesKey, corpId);
    }

    private void requireEnabled() {
        if (!"true".equalsIgnoreCase(config.get("wecom.enabled"))) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "企微机器人未启用(wecom.enabled)");
        }
    }

    @GetMapping
    public String urlVerify(@RequestParam("msg_signature") String sig,
                            @RequestParam String timestamp,
                            @RequestParam String nonce,
                            @RequestParam String echostr) {
        requireEnabled();
        WecomCrypto crypto = crypto();
        if (!crypto.verify(sig, timestamp, nonce, echostr)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "signature mismatch");
        }
        return crypto.decrypt(echostr); // 企微要求明文回显
    }

    @PostMapping(produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> callback(@RequestParam("msg_signature") String sig,
                                           @RequestParam String timestamp,
                                           @RequestParam String nonce,
                                           @RequestBody String body) {
        requireEnabled();
        WecomCrypto crypto = crypto();
        String encrypt = WecomCrypto.xmlField(body, "Encrypt");
        if (!crypto.verify(sig, timestamp, nonce, encrypt)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("<xml><error>signature mismatch</error></xml>");
        }
        String xml = crypto.decrypt(encrypt);
        String msgType = WecomCrypto.xmlField(xml, "MsgType");
        String from = WecomCrypto.xmlField(xml, "FromUserName");
        String content = WecomCrypto.xmlField(xml, "Content");
        if (!"text".equals(msgType) || content.isBlank()) {
            return ResponseEntity.ok(crypto.replyXml(textReplyXml(from, "暂只支持文本消息")));
        }
        String reply = agentPort.runBlocking("im-wecom-" + from, content);
        return ResponseEntity.ok(crypto.replyXml(textReplyXml(from, reply == null || reply.isBlank() ? "(无回复)" : reply)));
    }

    private String textReplyXml(String toUser, String content) {
        return "<xml><ToUserName><![CDATA[" + toUser + "]]></ToUserName>"
                + "<FromUserName><![CDATA[" + config.get("wecom.corp-id") + "]]></FromUserName>"
                + "<CreateTime>" + (System.currentTimeMillis() / 1000) + "</CreateTime>"
                + "<MsgType><![CDATA[text]]></MsgType>"
                + "<Content><![CDATA[" + content.replace("]]>", "]]&gt;") + "]]></Content></xml>";
    }
}

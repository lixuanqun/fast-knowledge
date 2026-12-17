package com.fk.next.server.draft;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * AI 起草入口(M0.5)。SSE 协议与 /api/qa/ask 同构(前端 api/drafts.js 复用解析器),
 * 成功流末尾多一个 {"type":"draft_saved","data":{pageId,...}} 结构事件。
 * 鉴权:挂 /api/** 自动过 JwtAuthFilter。
 */
@RestController
@RequestMapping("/api/drafts")
public class DraftController {

    private final DraftService drafts;

    public DraftController(DraftService drafts) {
        this.drafts = drafts;
    }

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> draft(@RequestBody Map<String, String> body) {
        String topic = body.getOrDefault("topic", "");
        String material = body.get("material");
        if (topic.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "topic is required");
        }
        return drafts.draft(topic, material);
    }
}

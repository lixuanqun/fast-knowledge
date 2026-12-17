package com.fk.next.server.research;

import com.fk.next.server.space.SpaceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * 深度研究端点(M1-I):POST /api/research {topic, spaceId} → SSE(step 事件 + draft_saved)。
 * 产物为 DRAFT 页(人审核转正),引用全程携带(验收原则 2)。
 */
@RestController
@RequestMapping("/api/research")
public class ResearchController {

    private final DeepResearchService research;
    private final SpaceService spaces;

    public ResearchController(DeepResearchService research, SpaceService spaces) {
        this.research = research;
        this.spaces = spaces;
    }

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> start(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String topic = body.getOrDefault("topic", "").strip();
        String spaceId = body.getOrDefault("spaceId", "default");
        if (topic.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "topic is required");
        }
        spaces.requireWrite(spaceId, spaces.actor(request));
        return research.research(topic, spaceId);
    }
}

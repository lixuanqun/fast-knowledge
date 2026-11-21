package com.fk.next.server.qa;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 问答历史查询（C2 会话表） */
@RestController
@RequestMapping("/api/qa/history")
public class QaHistoryController {

    private final QaSessionRepository sessions;

    public QaHistoryController(QaSessionRepository sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/{sessionId}")
    public List<Map<String, Object>> history(@PathVariable String sessionId,
                                             @RequestParam(defaultValue = "20") int limit) {
        return sessions.recentBySession(sessionId, limit);
    }
}

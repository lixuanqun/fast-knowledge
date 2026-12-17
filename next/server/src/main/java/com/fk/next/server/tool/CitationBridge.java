package com.fk.next.server.tool;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 引用桥(M1-D/M1-H):每会话工具实例把 kb_search/kb_deep_search 命中与 Agentic 步骤上报到此;
 * adapter 在 RUN_FINISHED 前出栈为 refs 事件({hits, steps}),前端引用芯片+检索过程可视化,
 * QaController 同值落 fk_qa_session.refs_json(C2 引用字段)。
 */
@Component
public class CitationBridge {

    private final Map<String, List<Map<String, Object>>> pendingHits = new ConcurrentHashMap<>();
    private final Map<String, List<String>> pendingSteps = new ConcurrentHashMap<>();

    public void record(String sessionId, List<Map<String, Object>> hits) {
        if (sessionId == null || hits == null || hits.isEmpty()) return;
        pendingHits.merge(sessionId, new ArrayList<>(hits), (a, b) -> {
            a.addAll(b);
            return a;
        });
    }

    public void recordSteps(String sessionId, List<String> steps) {
        if (sessionId == null || steps == null || steps.isEmpty()) return;
        pendingSteps.merge(sessionId, new ArrayList<>(steps), (a, b) -> {
            a.addAll(b);
            return a;
        });
    }

    /** 出栈(run 结束即取走,防跨 run 泄漏):{hits:[...], steps:[...]} */
    public Map<String, Object> take(String sessionId) {
        List<Map<String, Object>> hits = sessionId == null ? null : pendingHits.remove(sessionId);
        List<String> steps = sessionId == null ? null : pendingSteps.remove(sessionId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("hits", hits == null ? List.of() : hits);
        out.put("steps", steps == null ? List.of() : steps);
        return out;
    }

    public boolean hasAny(String sessionId) {
        if (sessionId == null) return false;
        List<Map<String, Object>> h = pendingHits.get(sessionId);
        List<String> s = pendingSteps.get(sessionId);
        return (h != null && !h.isEmpty()) || (s != null && !s.isEmpty());
    }
}

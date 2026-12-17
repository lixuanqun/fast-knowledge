package com.fk.next.server.tool;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 引用桥(M1-D):每会话工具实例把 kb_search 命中上报到此,adapter 在 RUN_FINISHED 前
 * 出栈为 refs 事件(前端引用芯片),QaController 同值落 fk_qa_session.refs_json(C2 引用字段启用)。
 *
 * 为什么不走框架工具结果事件:AgentScope 2.0.5 的 streamEvents 在本装配下不发
 * ToolResultDataDeltaEvent(实测 ToolResultEndEvent 有、delta 无,见适配器诊断日志),
 * 而每会话工具实例(F4 隔离的延伸)天然持有 sessionId,桥接零猜测。
 */
@Component
public class CitationBridge {

    private final Map<String, List<Map<String, Object>>> pending = new ConcurrentHashMap<>();

    public void record(String sessionId, List<Map<String, Object>> hits) {
        if (sessionId == null || hits == null || hits.isEmpty()) return;
        pending.merge(sessionId, hits, (a, b) -> {
            var merged = new java.util.ArrayList<>(a);
            merged.addAll(b);
            return merged;
        });
    }

    /** 出栈(run 结束即取走,防跨 run 泄漏) */
    public List<Map<String, Object>> take(String sessionId) {
        return sessionId == null ? List.of() : pending.remove(sessionId);
    }
}

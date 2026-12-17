package com.fk.next.server.tool;

import com.fk.next.server.search.AgenticSearchService;
import com.fk.next.server.search.SearchService;
import com.fk.next.server.space.SessionSpaceRegistry;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * kb_deep_search 工具(M1-H Agentic 检索):规划→多路→自评→重检索(限 2 轮)+ 重排。
 * 与 kb_search 分工:单点事实用 kb_search;多跳/复合/对比类问题用 kb_deep_search(sysPrompt 指引)。
 * 步骤与命中经 CitationBridge 随 refs 事件下发(前端检索过程可视化 + 引用芯片)。
 * 每会话实例(同 KbSearchTool):sessionId 绑定,空间经 SessionSpaceRegistry 取。
 */
public class KbDeepSearchTool {

    private final AgenticSearchService agentic;
    private final CitationBridge bridge;
    private final SessionSpaceRegistry sessionSpaces;
    private final String sessionId;

    public KbDeepSearchTool(AgenticSearchService agentic, CitationBridge bridge,
                            SessionSpaceRegistry sessionSpaces, String sessionId) {
        this.agentic = agentic;
        this.bridge = bridge;
        this.sessionSpaces = sessionSpaces;
        this.sessionId = sessionId;
    }

    @Tool(
            name = "kb_deep_search",
            description = "Agentic 深度检索：自动规划、多路检索、自评充分性并重检索（最多 2 轮）。"
                    + "用于多跳、复合、对比类问题；单点事实问题用 kb_search。",
            readOnly = true,
            concurrencySafe = true
    )
    public String kbDeepSearch(
            @ToolParam(name = "query", description = "复合问题，例如：A 类设备与危化品仓库在巡检频次上的差异") String query
    ) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty()) return "{\"hits\":[]}";
        AgenticSearchService.Result result = agentic.searchAgentic(q, sessionSpaces.spaceOf(sessionId));
        bridge.recordSteps(sessionId, result.steps());
        List<Map<String, Object>> refs = new ArrayList<>();
        StringBuilder sb = new StringBuilder("{\"hits\":[");
        for (int i = 0; i < result.hits().size(); i++) {
            SearchService.Hit h = result.hits().get(i);
            if (i > 0) sb.append(",");
            sb.append("{\"chunkId\":\"").append(json(h.blockId()))
              .append("\",\"pageId\":\"").append(json(h.pageId()))
              .append("\",\"source\":\"").append(json(h.pageTitle()))
              .append("\",\"kind\":\"").append(json(h.kind()))
              .append("\",\"text\":\"").append(json(h.snippet())).append("\"}");
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("chunkId", h.blockId());
            ref.put("pageId", h.pageId());
            ref.put("source", h.pageTitle());
            ref.put("kind", h.kind());
            ref.put("text", h.snippet());
            refs.add(ref);
        }
        bridge.record(sessionId, refs);
        return sb.append("]}").toString();
    }

    private String json(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}

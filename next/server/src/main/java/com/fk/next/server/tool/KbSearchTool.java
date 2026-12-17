package com.fk.next.server.tool;

import com.fk.next.server.gap.GapRepository;
import com.fk.next.server.search.SearchService;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * kb_search 产品工具(M1-D:块级混合检索)。**每会话实例**(F4 隔离的延伸):
 * 构造时绑定 sessionId,命中经 CitationBridge 上报为引用事件(前端芯片 + refs_json 落库)。
 *
 * 感知层职责:每次检索记 fk_search_log;零命中记 fk_gap_query(缺口信号,M1-A)。
 */
public class KbSearchTool {

    private static final int TOP_K = 3;

    private final SearchService search;
    private final GapRepository gaps;
    private final CitationBridge bridge;
    private final String sessionId;
    private final com.fk.next.server.space.SessionSpaceRegistry sessionSpaces;

    public KbSearchTool(SearchService search, GapRepository gaps, CitationBridge bridge,
                        String sessionId, com.fk.next.server.space.SessionSpaceRegistry sessionSpaces) {
        this.search = search;
        this.gaps = gaps;
        this.bridge = bridge;
        this.sessionId = sessionId;
        this.sessionSpaces = sessionSpaces;
    }

    @Tool(
            name = "kb_search",
            description = "在知识库中检索与查询相关的知识块，返回带 chunkId/pageId 与来源标题的文本片段。"
                    + "回答事实类问题前必须先调用本工具。",
            readOnly = true,
            concurrencySafe = true
    )
    public String kbSearch(
            @ToolParam(name = "query", description = "检索问题，例如：A 类设备的检修周期") String query
    ) {
        String q = query == null ? "" : query.strip();
        String space = sessionSpaces.spaceOf(sessionId); // 权限内嵌检索:会话绑定空间
        List<SearchService.Hit> hits = q.isEmpty() ? List.of() : search.search(q, TOP_K, space);
        gaps.logSearch(sessionId, q, hits.size());
        if (hits.isEmpty() && !q.isEmpty()) {
            gaps.recordGap(q); // 缺口信号：检索无结果 = 知识缺失候选
        }
        List<Map<String, Object>> refs = new ArrayList<>();
        StringBuilder sb = new StringBuilder("{\"hits\":[");
        for (int i = 0; i < hits.size(); i++) {
            SearchService.Hit h = hits.get(i);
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
        sb.append("]}");
        bridge.record(sessionId, refs);
        return sb.toString();
    }

    private String json(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}

package com.fk.next.server.tool;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

/**
 * kb_search 产品工具（M0 桩）。
 *
 * M1 替换为真实混合检索（向量+关键词+权限过滤内嵌两路分支）。
 * 桩保持与 spike 相同的行为面：返回带 chunkId/source 的 JSON 命中列表，
 * 保证引用链路（chunk id → 前端高亮）从 M0 起就是一等公民。
 */
public class KbSearchTool {

    @Tool(
            name = "kb_search",
            description = "在知识库中检索与查询相关的知识块，返回带 chunkId 与来源的文本片段。"
                    + "回答事实类问题前必须先调用本工具。",
            readOnly = true,
            concurrencySafe = true
    )
    public String kbSearch(
            @ToolParam(name = "query", description = "检索问题，例如：A 类设备的检修周期") String query
    ) {
        // M0 桩数据（真实块结构：chunkId + source + text + anchor 预留）
        return "{\"hits\":["
                + "{\"chunkId\":\"chunk-demo-001\",\"source\":\"设备检修制度 v3\",\"text\":\"A 类设备检修周期为每 6 个月一次。\"},"
                + "{\"chunkId\":\"chunk-demo-002\",\"source\":\"2026 年修订说明\",\"text\":\"自 2026-01 起，A 类设备检修周期调整为每 4 个月一次。\"}"
                + "]}";
    }
}

package com.fk.spike.agentscope.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

/**
 * 模拟"知识库检索"工具：Spike 门禁的最小可用形态。
 * 真实产品里这个工具走混合检索（向量+关键词+权限过滤），
 * spike 只验证注解、schema 生成、调用回路与事件流。
 */
public class KnowledgeTools {

    @Tool(
            name = "kb_search",
            description = "在知识库中检索与查询相关的知识块。返回带引用 id 的文本片段。"
                    + " 当回答问题需要事实依据时必须先调用本工具。",
            readOnly = true,
            concurrencySafe = true
    )
    public String kbSearch(
            @ToolParam(name = "query", description = "检索问题，例如：检修周期是多少")
            String query
    ) {
        // 桩数据：模拟命中两个块
        return "{\"hits\":["
                + "{\"chunkId\":\"chunk-001\",\"source\":\"设备检修制度 v3\",\"text\":\"A 类设备检修周期为每 6 个月一次。\"},"
                + "{\"chunkId\":\"chunk-002\",\"source\":\"2026 年修订说明\",\"text\":\"自 2026-01 起，A 类设备检修周期调整为每 4 个月一次。\"}"
                + "]}";
    }

    @Tool(
            name = "kb_slow_tool",
            description = "慢速工具：睡眠 20 秒后返回。用于断点恢复攻击测试（Spike#2），"
                    + "仅在攻击模式下会被调用。",
            readOnly = true
    )
    public String kbSlowTool(
            @ToolParam(name = "payload", description = "任意负载，会被存入状态")
            String payload
    ) {
        try {
            Thread.sleep(20_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "slow-done:" + payload;
    }
}

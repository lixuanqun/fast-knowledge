package com.fk.spike.agentscope.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

/**
 * Spike#4 HITL：需要审批的"危险"工具。
 * 权限引擎规则会把 kb_delete 置为 ASK → 触发 RequireUserConfirmEvent 挂起；
 * 审批通过后（下次 call 带 ConfirmResult metadata）恢复执行。
 */
public class DangerousTools {

    @Tool(
            name = "kb_delete",
            description = "删除知识库中的指定块。危险操作，需要用户确认。",
            readOnly = false,
            concurrencySafe = false
    )
    public String kbDelete(
            @ToolParam(name = "chunkId", description = "要删除的知识块 id") String chunkId
    ) {
        return "deleted:" + chunkId;
    }
}

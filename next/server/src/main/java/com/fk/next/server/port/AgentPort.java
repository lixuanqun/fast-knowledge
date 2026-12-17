package com.fk.next.server.port;

import java.util.List;

/**
 * AgentPort——产品代码对"Agent 能力"的全部依赖面（C1 防腐层，零框架 import）。
 *
 * 设计原则：
 *  - 产品侧类型自持：事件/引用/确认请求都是我们的模型，换框架不改产品代码
 *  - 会话由产品 ID 驱动（F1）：sessionId 即产品概念，映射细节在 adapter
 *  - 事件模型与 AG-UI 协议对齐（前端可直接消费），但类型属于我们
 */
public interface AgentPort {

    /** 发起一次带工具的流式问答。事件经回调推送；返回本次 run 的句柄 */
    RunHandle ask(String sessionId, String question, EventSink sink);

    /** HITL：对挂起的确认请求给出裁决（批准/拒绝），恢复 agent 执行 */
    void resumeConfirm(String sessionId, String confirmId, boolean approved);

    /** 探测会话是否有持久化运行态（断点恢复） */
    boolean hasSessionState(String sessionId);

    /** 关闭产品会话（释放 agent 实例；起草类一次性会话跑完即关，F4 卫生） */
    void closeSession(String sessionId);

    /** 阻塞式单轮 run，返回全文（巡检/批处理用；交互式场景走 ask 流式） */
    String runBlocking(String sessionId, String prompt);

    /** 事件出口——产品自有事件模型（对齐 AG-UI 语义） */
    interface EventSink {
        void onEvent(AgentStreamEvent event);
    }

    /** run 句柄：可取消 */
    interface RunHandle {
        void cancel();
    }

    /** 流事件（对齐 AG-UI：run/text-message/tool-call/confirm） */
    record AgentStreamEvent(
            Type type,
            String runId,
            String messageId,
            String delta,          // TEXT_DELTA
            String text,           // TEXT_DONE / RESULT
            ToolCallInfo toolCall, // TOOL_* / CONFIRM_REQUIRED
            ConfirmRequest confirm // CONFIRM_REQUIRED
    ) {
        public enum Type {
            RUN_STARTED, TEXT_DELTA, TEXT_DONE, TOOL_CALL_STARTED, TOOL_CALL_DONE,
            CONFIRM_REQUIRED, REFS, RUN_FINISHED, RUN_ERROR
        }
    }

    /** 工具调用信息（引用溯源的载体） */
    record ToolCallInfo(String toolCallId, String toolName, String argumentsJson, String resultPreview) {}

    /** 确认请求：挂起等待人裁决（对齐 spike 验证的 RequireUserConfirmEvent 语义） */
    record ConfirmRequest(String confirmId, String toolName, List<ToolCallInfo> toolCalls) {}
}

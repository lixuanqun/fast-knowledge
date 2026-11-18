package com.fk.spike.agentscope.port;

/**
 * Spike#8：AgentPort 防腐层样例。
 *
 * 产品代码（controller/service）只依赖本接口族，零 AgentScope import。
 * 实现类（adapter 包）才接触框架。换框架 = 重写 adapter，产品代码不动。
 * 这是选型文档 C1（防腐层）的最小落地证明。
 */
public interface AgentPort {

    /** 流式问答：以回调消费事件流（自有事件模型，非框架类型） */
    void ask(String sessionId, String question, java.util.function.Consumer<PortEvent> callback);

    /** HITL：注入审批结果恢复挂起的会话 */
    void resumeWithConfirm(String sessionId, boolean approved);

    /** 事件模型：与 AG-UI 事件对齐但由我们定义 */
    record PortEvent(String type, String delta, String result) {}
}

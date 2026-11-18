package com.fk.next.server.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.state.AgentStateStore;

/**
 * F1 会话装配层（spike 实锤的解）+ F4（每请求独立 agent 实例）。
 *
 * spike 发现：streamEvents 默认走匿名会话（全部落 __anon__ 单 key），
 * 且共享 agent 实例会残留 pending confirm 幽灵挂起。本工厂负责：
 *
 *  1. 为每个产品级 sessionId 构造独立 agent 实例（F4 隔离）
 *  2. 实例的 defaultSessionId = 产品 sessionId（F1 映射：state key 不再匿名）
 *  3. 实例缓存与上限（M0 简化为 LRU + 最大并发会话数）
 *
 * 产品语义状态（任务/审批/引用）落自有表（C2），此处只管 agent 运行态。
 */
public class AgentSessionManager {

    private static final int MAX_CACHED = 200;

    private final ReActAgent template;
    private final AgentStateStore stateStore;
    private final java.util.Map<String, ReActAgent> cache =
            new java.util.concurrent.ConcurrentHashMap<>(
                    new java.util.LinkedHashMap<>(16, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(java.util.Map.Entry<String, ReActAgent> eldest) {
                            return size() > MAX_CACHED;
                        }
                    });

    public AgentSessionManager(ReActAgent template, AgentStateStore stateStore) {
        this.template = template;
        this.stateStore = stateStore;
    }

    /** 取（或建）指定会话的 agent 实例——每次产品会话一个实例，sessionId 显式映射 */
    public ReActAgent forSession(String sessionId) {
        return cache.compute(sessionId, (sid, existing) -> {
            if (existing != null) {
                return existing;
            }
            // 每会话克隆模板装配：state key = 产品 sessionId（F1），实例独立（F4）
            return ReActAgent.builder()
                    .name(template.getName())
                    .sysPrompt(null) // 模板的 sysPrompt 经 builder 重新装载
                    .model(template.getModel())
                    .toolkit(template.getToolkit())
                    .stateStore(stateStore)
                    .defaultSessionId(sid)
                    .maxIters(10)
                    .build();
        });
    }

    /** 会话结束（产品语义上的关闭）→ 关实例释放资源 */
    public void closeSession(String sessionId) {
        ReActAgent agent = cache.remove(sessionId);
        if (agent != null) {
            try {
                agent.close();
            } catch (Exception ignored) {
                // AutoCloseable 关闭失败不阻塞会话清理
            }
        }
    }
}

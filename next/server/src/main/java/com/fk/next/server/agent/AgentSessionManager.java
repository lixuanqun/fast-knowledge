package com.fk.next.server.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.state.AgentStateStore;

import java.util.Map;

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
 * M0.5：多模板注册表——sessionId 命名空间路由（"draft-*" → page-drafter 起草 agent，
 * 其余 → 默认问答模板）。AgentPort 接口零改动（C1 防腐层不破）。
 *
 * 产品语义状态（任务/审批/引用）落自有表（C2），此处只管 agent 运行态。
 */
public class AgentSessionManager {

    private static final int MAX_CACHED = 200;

    /** 模板规格：克隆参数以模板为准，maxIters 单独携带（模板 getter 不暴露） */
    public record Spec(ReActAgent template, int maxIters) {}

    private final Map<String, Spec> templates;
    private final String defaultTemplate;
    private final AgentStateStore stateStore;
    /** M2-E 工作台:运行时注册的自定义 agent 模板(name → Spec) */
    private final Map<String, Spec> dynamicTemplates = new java.util.concurrent.ConcurrentHashMap<>();
    /** 每会话 Toolkit 工厂(M1-D):工具实例绑定 sessionId(F4 隔离延伸 + 引用桥上报) */
    private final java.util.function.Function<String, io.agentscope.core.tool.Toolkit> toolkitFactory;
    /** 模型供给(M1-F 配置即生效):新会话取当前配置模型,存量会话保持旧实例 */
    private final java.util.function.Supplier<io.agentscope.core.model.Model> modelSupplier;
    private final java.util.Map<String, ReActAgent> cache =
            new java.util.concurrent.ConcurrentHashMap<>(
                    new java.util.LinkedHashMap<>(16, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(java.util.Map.Entry<String, ReActAgent> eldest) {
                            return size() > MAX_CACHED;
                        }
                    });

    public AgentSessionManager(Map<String, Spec> templates, String defaultTemplate, AgentStateStore stateStore,
                               java.util.function.Function<String, io.agentscope.core.tool.Toolkit> toolkitFactory,
                               java.util.function.Supplier<io.agentscope.core.model.Model> modelSupplier) {
        if (templates == null || !templates.containsKey(defaultTemplate)) {
            throw new IllegalArgumentException("templates must contain defaultTemplate: " + defaultTemplate);
        }
        this.templates = Map.copyOf(templates);
        this.defaultTemplate = defaultTemplate;
        this.stateStore = stateStore;
        this.toolkitFactory = toolkitFactory;
        this.modelSupplier = modelSupplier;
    }

    /** M2-E:注册/更新自定义 agent 模板(工作台创建/编辑时调用) */
    public void registerTemplate(String name, Spec spec) {
        dynamicTemplates.put(name, spec);
    }

    public void unregisterTemplate(String name) {
        dynamicTemplates.remove(name);
    }

    /** 取（或建）指定会话的 agent 实例——每次产品会话一个实例，sessionId 显式映射 */
    public ReActAgent forSession(String sessionId) {
        return cache.compute(sessionId, (sid, existing) -> {
            if (existing != null) {
                return existing;
            }
            Spec spec = templates.getOrDefault(templateFor(sid), templates.get(defaultTemplate));
            String resolved = templateFor(sid);
            if (dynamicTemplates.containsKey(resolved)) spec = dynamicTemplates.get(resolved);
            ReActAgent t = spec.template();
            // 每会话克隆模板装配：state key = 产品 sessionId（F1），实例独立（F4）
            return ReActAgent.builder()
                    .name(t.getName())
                    .sysPrompt(t.getSysPrompt()) // 修复：原传 null 会丢系统提示词（builder 不会自动继承模板）
                    .model(modelSupplier.get()) // M1-F:配置即生效,新会话取当前模型
                    .toolkit(toolkitFactory.apply(sid)) // 每会话独立工具实例（sessionId 绑定）
                    .stateStore(stateStore)
                    .defaultSessionId(sid)
                    .maxIters(spec.maxIters())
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

    /** sessionId 命名空间 → 模板名（起草/质检/工单/自定义 agent 会话一次性使用，跑完即 closeSession） */
    private String templateFor(String sessionId) {
        if (sessionId != null && sessionId.startsWith("draft-")) return "page-drafter";
        if (sessionId != null && sessionId.startsWith("verify-")) return "page-verifier";
        if (sessionId != null && sessionId.startsWith("work-")) return "worker";
        if (sessionId != null && sessionId.startsWith("custom-")) {
            for (String name : dynamicTemplates.keySet()) {
                if (sessionId.startsWith("custom-" + name + "-")) return name;
            }
        }
        return defaultTemplate;
    }
}

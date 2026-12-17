package com.fk.next.server.config;

import com.fk.next.server.agent.AgentSessionManager;
import io.agentscope.spring.boot.agui.common.AguiAgentRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

/**
 * AG-UI 标准事件面(M2-G):/agui/run 供外部 AG-UI 客户端(Copilot 集成/标准栈前端)。
 *
 * 注册形态:registerFactory + starter 的 ThreadSessionManager 每 threadId 缓存一次 supplier
 * → 每线程独立 agent 实例(F4 保持);线程内多轮复用同实例(对话连续)。
 * 与产品面分工(文档化偏差):产品 UI 走 /api/qa/ask(携带 refs/steps 等自定义富事件),
 * /agui/run 作为标准互操作面;两者共享 AgentPort/会话装配层(C1 防腐不破)。
 * 安全:/agui 在 JwtAuthFilter 之外(同 /mcp),生产以网络层/网关限制(部署 Runbook 注明)。
 */
@Configuration
public class AguiConfig {

    @Bean
    public AguiAgentRegistryCustomizer kiveAguiRegistry(AgentSessionManager sessions) {
        return registry -> registry.registerFactory(
                "kb-assistant",
                () -> sessions.forSession("agui-" + UUID.randomUUID()));
    }
}

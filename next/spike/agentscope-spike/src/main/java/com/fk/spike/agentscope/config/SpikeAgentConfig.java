package com.fk.spike.agentscope.config;

import com.fk.spike.agentscope.tools.DangerousTools;
import com.fk.spike.agentscope.tools.KnowledgeTools;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.jdbc.dialect.vendor.H2Dialect;
import io.agentscope.extensions.jdbc.state.JdbcAgentStateStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Spike 装配：显式构建带 JDBC 状态存储的 ReActAgent。
 *
 * 关键点（门禁验证内容）：starter 的 AgentscopeAutoConfiguration 生产的
 * ReActAgent 并不接 stateStore——要拿到断点恢复能力必须自建 Agent bean
 * （starter 侧 @ConditionalOnMissingBean 会自动让位）。这证明"装配可控性"
 * 成立，但也说明产品落地要自己负责 Agent 装配线（进 spike 报告）。
 */
@Configuration
public class SpikeAgentConfig {

    @Bean
    public AgentStateStore agentStateStore(DataSource dataSource) {
        H2Dialect h2 = new H2Dialect();
        h2.bindDataSource(dataSource);
        // 三参构造 = createIfNotExist=true
        return new JdbcAgentStateStore(dataSource, h2, true);
    }

    @Bean
    public Toolkit spikeToolkit() {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new KnowledgeTools());
        toolkit.registerTool(new DangerousTools());
        return toolkit;
    }

    /**
     * Spike#5 workaround agent：工具为 McpProxyTool（本地 @Tool 内嵌官方 MCP
     * SDK client 直连自建 server）。验证 MCP client 消费路线不被 bridge bug 阻塞。
     */
    @Bean
    public ReActAgent mcpProxyAgent(Model model,
                                    AgentStateStore stateStore,
                                    @Value("${agentscope.agent.sys-prompt:}") String sysPrompt) {
        Toolkit proxyToolkit = new Toolkit();
        proxyToolkit.registerTool(new com.fk.spike.agentscope.tools.McpProxyTool());
        return ReActAgent.builder()
                .name("mcp-proxy-agent")
                .sysPrompt("你是知识库助手，必须调用 remote_kb_search 工具查询后回答，引用来源。")
                .model(model)
                .toolkit(proxyToolkit)
                .stateStore(stateStore)
                .maxIters(6)
                .build();
    }

    /**
     * 自建 Agent：接入 JDBC 状态存储。会话记忆走 state 机制
     * （Builder 无 .memory()——Memory 由框架在 stateStore 存在下自行接管）。
     * Spike#4：kb_delete 配 ASK 规则 → 触发 HITL 确认挂起。
     * Spike#6：@AguiAgentId 注册进 AG-UI registry，经 /agui/run 暴露。
     */
    @Bean
    @io.agentscope.spring.boot.agui.common.AguiAgentId("spike-agent")
    public ReActAgent spikeAgent(Model model,
                                  Toolkit toolkit,
                                  AgentStateStore stateStore,
                                  @Value("${agentscope.agent.sys-prompt:}") String sysPrompt) {
        return ReActAgent.builder()
                .name("spike-agent")
                .sysPrompt(sysPrompt)
                .model(model)
                .toolkit(toolkit)
                .stateStore(stateStore)
                .permissionContext(PermissionContextState.builder()
                        .mode(PermissionMode.DEFAULT)
                        .addAskRule("kb_delete",
                                new PermissionRule("kb_delete", "", PermissionBehavior.ASK, "spike"))
                        .build())
                .maxIters(10)
                .build();
    }
}

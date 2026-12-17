package com.fk.next.server.config;

import com.fk.next.server.agent.AgentSessionManager;
import com.fk.next.server.adapter.AgentscopeAgentAdapter;
import com.fk.next.server.draft.DraftPrompts;
import com.fk.next.server.port.AgentPort;
import com.fk.next.server.tool.KbSearchTool;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.jdbc.dialect.vendor.H2Dialect;
import io.agentscope.extensions.jdbc.state.JdbcAgentStateStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.Map;

/**
 * Agent 装配线（产品形态，沿 spike 验证的全部模式）：
 *  - AgentStateStore：JDBC（H2/MySQL/PG 方言切换）
 *  - 模板 Agent：starter 的 Model + 自有 Toolkit；无 stateStore（模板不可运行）
 *  - AgentSessionManager：F1 会话映射 + F4 实例隔离
 *  - AgentPort：对外唯一出口（C1）
 */
@Configuration
public class AgentConfig {

    @Bean
    public AgentStateStore agentStateStore(DataSource dataSource) {
        H2Dialect dialect = new H2Dialect();
        dialect.bindDataSource(dataSource);
        return new JdbcAgentStateStore(dataSource, dialect, true);
    }

    /** 每会话 Toolkit 工厂(M1-D):kb_search 实例绑定 sessionId,命中经 CitationBridge 上报为引用 */
    @Bean
    public java.util.function.Function<String, Toolkit> sessionToolkitFactory(
            com.fk.next.server.search.SearchService searchService,
            com.fk.next.server.search.AgenticSearchService agenticSearchService,
            com.fk.next.server.gap.GapRepository gapRepository,
            com.fk.next.server.tool.CitationBridge bridge,
            com.fk.next.server.space.SessionSpaceRegistry sessionSpaces,
            com.fk.next.server.mcp.McpClientService mcpClientService,
            com.fk.next.server.agentw.AgentWorkbenchRepository agentWorkbenchRepository) {
        return sessionId -> {
            Toolkit toolkit = new Toolkit();
            // M2-E 自定义 agent:按 agent.tools 配置装配工具子集
            java.util.Set<String> toolset = customToolset(sessionId, agentWorkbenchRepository);
            if (toolset == null || toolset.contains("kb_search")) {
                toolkit.registerTool(new KbSearchTool(searchService, gapRepository, bridge, sessionId, sessionSpaces));
            }
            if (toolset == null || toolset.contains("kb_deep_search")) {
                toolkit.registerTool(new com.fk.next.server.tool.KbDeepSearchTool(
                        agenticSearchService, bridge, sessionSpaces, sessionId));
            }
            if (mcpClientService.enabled() && (toolset == null || toolset.contains("mcp"))) {
                toolkit.registerTool(new com.fk.next.server.mcp.McpRemoteTools(mcpClientService));
            }
            return toolkit;
        };
    }

    /** sessionId → 自定义 agent 工具集;非 custom 会话返回 null(默认全量) */
    private java.util.Set<String> customToolset(String sessionId,
                                                 com.fk.next.server.agentw.AgentWorkbenchRepository repo) {
        if (sessionId == null || !sessionId.startsWith("custom-")) return null;
        for (Map<String, Object> a : repo.list(true)) {
            String name = String.valueOf(a.get("name"));
            if (sessionId.startsWith("custom-" + name + "-")) {
                return new java.util.HashSet<>(java.util.Arrays.asList(
                        String.valueOf(a.get("tools")).split(",")));
            }
        }
        return null;
    }

    /** 工单模板 agent（M1-H）：中性系统提示、无工具——Agentic 检索的规划/自评/改写子调用 */
    @Bean
    public ReActAgent workerTemplate(Model model) {
        return ReActAgent.builder()
                .name("worker")
                .sysPrompt("你是任务执行助手。严格按用户指令输出要求的结果格式，只输出结果本身，不要解释。")
                .model(model)
                .toolkit(new Toolkit())
                .maxIters(1)
                .build();
    }

    @Bean
    public AgentSessionManager agentSessionManager(ReActAgent agentTemplate,
                                                   ReActAgent draftAgentTemplate,
                                                   ReActAgent verifyAgentTemplate,
                                                   ReActAgent workerTemplate,
                                                   AgentStateStore stateStore,
                                                   java.util.function.Function<String, Toolkit> sessionToolkitFactory,
                                                   com.fk.next.server.admin.ModelProvider modelProvider) {
        return new AgentSessionManager(
                java.util.Map.of(
                        "kb-assistant", new AgentSessionManager.Spec(agentTemplate, 10),
                        "page-drafter", new AgentSessionManager.Spec(draftAgentTemplate, 3),
                        "page-verifier", new AgentSessionManager.Spec(verifyAgentTemplate, 3),
                        "worker", new AgentSessionManager.Spec(workerTemplate, 1)),
                "kb-assistant", stateStore, sessionToolkitFactory, modelProvider::current);
    }

    @Bean
    public AgentPort agentPort(AgentSessionManager sessions, AgentStateStore stateStore,
                               com.fk.next.server.tool.CitationBridge bridge,
                               com.fk.next.server.admin.LlmTraceService trace) {
        return new AgentscopeAgentAdapter(sessions, stateStore, bridge, trace);
    }
    @Bean
    public ReActAgent agentTemplate(Model model,
                                    @Value("${agentscope.agent.sys-prompt:}") String sysPrompt) {
        // M1-D:模板不带 Toolkit(会话实例经 sessionToolkitFactory 拿每会话工具);空 Toolkit 占位
        return ReActAgent.builder()
                .name("kb-assistant")
                .sysPrompt(sysPrompt)
                .model(model)
                .toolkit(new Toolkit())
                .maxIters(10)
                .build();
    }

    /** 起草模板 agent（M0.5）：无工具纯生成，低 maxIters；产物一律落 DRAFT 待人审（AI 转正必须人工确认） */
    @Bean
    public ReActAgent draftAgentTemplate(Model model) {
        return ReActAgent.builder()
                .name("page-drafter")
                .sysPrompt(DraftPrompts.DRAFT_SYSTEM)
                .model(model)
                .toolkit(new Toolkit())
                .maxIters(3)
                .build();
    }

    /** 质检模板 agent（M2-A）：无工具纯判定，sysPrompt 要求严格 JSON 输出 */
    @Bean
    public ReActAgent verifyAgentTemplate(Model model) {
        return ReActAgent.builder()
                .name("page-verifier")
                .sysPrompt(com.fk.next.server.verify.VerifyPrompts.VERIFY_SYSTEM)
                .model(model)
                .toolkit(new Toolkit())
                .maxIters(3)
                .build();
    }
}

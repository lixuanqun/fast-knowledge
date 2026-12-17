package com.fk.next.server.agentw;

import com.fk.next.server.agent.AgentSessionManager;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Agent 工作台服务(M2-E):自定义 agent 的模板注册同步 + Skills 可移植打包。
 *
 * 模板同步:启动时与 CRUD 时把 fk_agent(enabled) 注册进 AgentSessionManager 动态模板表;
 * 会话路由 sessionId = "custom-{name}-{runId}"。
 * Skills 打包(产品方案 M2:"流程知识以 Agent Skills 可移植格式打包,MCP=传输层、Skills=知识封装"):
 *   导出 = agent.json(定义)+ SKILL.md(流程知识/玩法说明);导入 = agent.json 重建 agent。
 *   传输层由既有 MCP Server 承担(agent_run 工具,M1 自建 SDK 面)。
 */
@Service
public class AgentWorkbenchService {

    private static final Logger log = LoggerFactory.getLogger(AgentWorkbenchService.class);

    private final AgentWorkbenchRepository repo;
    private final AgentSessionManager sessions;
    private final Model model;

    public AgentWorkbenchService(AgentWorkbenchRepository repo, AgentSessionManager sessions, Model model) {
        this.repo = repo;
        this.sessions = sessions;
        this.model = model;
    }

    @PostConstruct
    public void registerAll() {
        for (Map<String, Object> a : repo.list(true)) {
            register(a);
        }
        log.info("[workbench] registered {} custom agent templates", repo.list(true).size());
    }

    public void register(Map<String, Object> agent) {
        String name = String.valueOf(agent.get("name"));
        ReActAgent template = ReActAgent.builder()
                .name("custom-" + name)
                .sysPrompt(String.valueOf(agent.get("sys_prompt")))
                .model(model)
                .toolkit(new Toolkit()) // 会话实例经 sessionToolkitFactory 按 tools 配置装配
                .maxIters(8)
                .build();
        sessions.registerTemplate(name, new AgentSessionManager.Spec(template, 8));
    }

    public void unregister(String name) {
        sessions.unregisterTemplate(name);
    }

    /** Skills 包:agent.json 内容 */
    public String skillJson(Map<String, Object> agent) {
        return "{\n"
                + "  \"format\": \"kive-skill/1\",\n"
                + "  \"name\": " + jsonStr(String.valueOf(agent.get("name"))) + ",\n"
                + "  \"kind\": " + jsonStr(String.valueOf(agent.get("kind"))) + ",\n"
                + "  \"sysPrompt\": " + jsonStr(String.valueOf(agent.get("sys_prompt"))) + ",\n"
                + "  \"tools\": " + jsonStr(String.valueOf(agent.get("tools"))) + ",\n"
                + "  \"transport\": \"mcp-streamable-http\",\n"
                + "  \"note\": \"流程知识见同包 SKILL.md;经 Kive MCP Server 的 agent_run 工具消费\"\n"
                + "}\n";
    }

    public String skillMd(Map<String, Object> agent) {
        return "# Skill: " + agent.get("name") + "\n\n"
                + "类型:" + agent.get("kind") + "\n工具:" + agent.get("tools") + "\n\n"
                + "## 流程知识(系统提示)\n\n" + agent.get("sys_prompt") + "\n\n"
                + "## 消费方式\n\n经 Kive MCP Server(Streamable HTTP)的 `agent_run(name, input)` 工具调用;\n"
                + "导入:Kive 管理界面「Agent 工作台 → 导入 skill.json」。\n";
    }

    private String jsonStr(String s) {
        return "\"" + (s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "")) + "\"";
    }
}

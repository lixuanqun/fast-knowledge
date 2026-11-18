package com.fk.spike.agentscope;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * AgentScope Java 2.0.5 spike 门禁工程。
 *
 * 目标（选型文档 §8 八项门禁）：
 *  1. Boot 4 + starter 启动，ReActAgent 流式工具调用
 *  2. 断点恢复攻击：kill 进程 → 同 sessionId 恢复
 *  3. 状态增长观测（issue #2173 面）
 *  4. HITL 审批流（单实例）
 *  5. MCP 双向
 *  6. OTLP→Langfuse + AG-UI
 *  7. 升级彩排 2.0.4→2.0.5
 *  8. ACL（AgentPort）落地样例
 *
 * 本类只负责启动；各门禁以独立 Runner/Controller 组织，互不干扰。
 */
@SpringBootApplication
public class SpikeApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpikeApplication.class, args);
    }
}

package com.fk.next.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Fast Knowledge 3.0 服务端（M0）。
 *
 * 分层（选型定案的 C1 防腐层 + F1 会话装配）：
 *  - port/     AgentPort 及产品侧接口（零框架 import）
 *  - adapter/  AgentScope 实现（唯一接触框架的层）
 *  - config/   装配（Agent/Toolkit/StateStore/会话装配层）
 *  - agent/    会话装配与 agent 生命周期（F1/F4 的解）
 *  - tool/     产品工具（@Tool，含 MCP proxy workaround 形态 F3）
 *  - mcp/      MCP Server 自建层（官方 SDK，C3）
 *  - web/      REST/AG-UI 入口
 */
@SpringBootApplication
@EnableScheduling // M1-A 缺口巡检定时任务
public class NextServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(NextServerApplication.class, args);
    }
}

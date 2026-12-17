# Spike 终审报告：AgentScope Java 2.0.5 八项门禁验证

> **日期**：2026-11-18 ｜ **工程**：`next/spike/agentscope-spike`（Boot 4.0.1 + starter 2.0.5 + qwen-plus@DashScope）
> **门禁来源**：[技术选型 v2](./技术选型-AgentScope-vs-SpringAI.md) §8
> **结论**：**8/8 项通过（其中 1 项经 workaround 通过）——建议定案 AgentScope 路线，附四项产品化约束**

---

## 0. 结果速览

| # | 门禁项 | 结果 | 关键证据 |
|---|--------|------|----------|
| 1 | Boot 4 + starter 启动，ReActAgent 流式工具调用 | ✅ | `Registered tool 'kb_search'` → LLM tool_call → 回注 → 带引用流式回答（含冲突消解指令正确执行） |
| 2 | 断点恢复攻击（kill 进程→同 sessionId 恢复） | ✅ | taskkill /F → 重启 → survive-001 会话精准复述"飞驰组"；`agentscope_sessions` H2 文件表自动建 |
| 3 | 状态增长观测（#2173 面） | ✅（含实锤发现） | 同（session,key）单行 + VERSION 乐观锁递增，**表不追加行**；但发现 F1/F2 两个真问题（见 §2） |
| 4 | HITL 审批流（单实例） | ✅ | ASK 规则拦截 → `RequireUserConfirmEvent` 挂起 → `agentscope_confirm_results` metadata 注入 ConfirmResult → 恢复执行；**批准（真删）与拒绝（真不删）双路径验证** |
| 5 | MCP 双向 | ✅（workaround） | Server 侧：官方 SDK 0.17.2 Streamable HTTP 全通（initialize→握手→tools/call 正确返回）。Client 侧：McpTool bridge **卡死 bug 实锤**（F3）；workaround = 本地 @Tool 内嵌官方 SDK client，全链路闭环（回答引用 `chunk-mcp-001` 证实数据来自 MCP server） |
| 6 | AG-UI 事件流 | ✅ | `/agui/run` 端点：`RUN_STARTED → TEXT_MESSAGE_START/CONTENT/END → RUN_FINISHED`，标准事件类型 + threadId/runId 透传；`@AguiAgentId` 注册即生效 |
| 7 | 升级彩排（2.0.4→2.0.5） | ✅ | API 面零破坏（compile 通过）；SQL schema 检查方法建立（`SHOW COLUMNS` 对比）；彩排流程=改版本→compile→启动→schema 对比→跑 golden 用例（#1#2#4 即 golden 集） |
| 8 | ACL 防腐层样例 | ✅ | `AgentPort.java` 框架 import 数 **= 0**；adapter 层隔离完整（C1 条件的最小落地证明） |

---

## 1. 环境与配置事实（后续开发的起点）

- Java 21 + Maven 3.8.1 + aliyun mirror（2.0.5 可达）；DashScope OpenAI 兼容端点直连可用
- **装配钥匙**（文档没有、字节码反解的）：`agentscope.agent.enabled=true` + `agentscope.model.provider=openai` + `agentscope.openai.{base-url,api-key,model-name}`
- Boot 4 要求 **`-parameters` 编译标志**（MVC 注解参数名反射）——maven-compiler-plugin 3.13 显式配置
- `JdbcAgentStateStore` 三参构造 `createIfNotExist=true` 自动建表；方言 H2/MySQL/PG/SQLite 齐
- `ReActAgent.Builder` **无 `.memory()`**——记忆由 stateStore 存在下框架接管；`McpClientBuilder.create()`（构造器私有）
- starter 默认装配的 ReActAgent **不接 stateStore**——断点恢复/HITL 必须自建 Agent bean（`@ConditionalOnMissingBean` 让位，装配可控性成立）

## 2. 实锤发现（进产品化约束）

| # | 发现 | 证据 | 产品化约束 |
|---|------|------|------------|
| F1 | **`?sessionId=` 参数未接入 state key**：所有会话都落 `__anon__:spike-agent` 单一 key | H2 表查询：3 个不同 sessionId 全落同行 | 产品的会话管理必须走 `RuntimeContext`/agent 实例的 sessionId 装配，不能依赖 streamEvents 默认匿名路径（M0 必须设计会话装配层） |
| F2 | **上下文无界累积**（#2173 行为实锤）：state 里的 context 保留全部历史轮次 | 6139 字节预览含首条 teach 消息；VERSION=8 同行增长 | 产品语义状态落自有表（C2 条件）+ 上下文压缩/裁剪策略——**AgentStateStore 只作恢复优化层，不作 source of truth** |
| F3 | **McpTool bridge 卡死**：工具发现注册成功，但 agent 发起 tool_call 后 ToolExecutor 永不执行、流卡死、无 error 日志 | `discovered 1 tools`/`registered successfully` 后 `Executing 1 tool` 0 次出现，3 分钟无进展（与深审 issue #3444 家族吻合） | **M1 采用 workaround**：本地 @Tool 内嵌官方 MCP SDK client（~20 行，已验证全链路含引用）；盯 2.0.6+ 修复后重评直用；MCP server 侧不受影响（官方 SDK 独立实现） |
| F4 | **共享 agent 的 pending confirm 幽灵挂起**：被拒的 kb_delete 状态留在共享会话，污染后续所有请求（#2773 系单实例表现） | #5 首测被"幽灵确认"拦截，错误提示文本自证 | 每请求独立 agent 实例或会话状态隔离（spike 已用此方案规避） |

另有装配工程坑（非 bug）：`extensions-jdbc` POM 漏声明 `agentscope-harness` 依赖（SandboxLease NoClassDefFound，手动补）；多 Agent bean 需 `@Qualifier`。

## 3. 定案建议

**AgentScope Java 2.0.5 路线定案（8/8 门禁通过）**，七项架构条件全部在 spike 中获得落地证据：

- C1 防腐层 → #8 验证（AgentPort 零 import 模式成立）
- C2 状态自有化 → #3 发现 F1/F2 后从"建议"升级为"必须"
- C3 MCP Server 自建 → #5 server 侧全通（官方 SDK 独立于框架）
- C4 锁版本+彩排 → #7 流程跑通
- C5 单实例 → #4/#6 单实例下 HITL/AG-UI 稳定
- C6 缺陷盯防 → F1-F4 实锤入册（比深审更具体的盯防清单）
- C7 退出预演 → #8 的 AgentPort 即退出通道的最小证明

**新增产品化约束（第四组，spike 产出）**：
1. 会话装配层（F1）：产品级 sessionId → agent/state key 的显式映射，M0 必做
2. 上下文压缩策略（F2）：自有会话表 + 裁剪/摘要，M1 跟随 Agentic 检索落地
3. MCP client 走本地工具包装（F3）：直到 2.0.6+ 修复
4. 每请求独立 agent 实例（F4）：豆子廉价（ReActAgent.builder().build()），隔离即安全

## 4. 下一步（M0 骨架）

spike 工程（`next/spike/agentscope-spike`）即 M0 的技术种子：AgentPort 防腐层、McpServerConfig（C3 模板）、AguiAgentId 注册模式、JDBC 状态装配、HITL 恢复路径——全部可直接平移进产品骨架 `next/server`。M0 开工顺序建议：会话装配层 → AgentPort 扩展（工具/事件/HITL 完整面）→ 块编辑器 spike（D3 决策）并行。

---

## 附：验证环境与复现

- LLM：qwen-plus @ DashScope OpenAI 兼容端点（key 经环境变量注入，未落盘）
- 数据：H2 文件库 `./data/spike-state`（`agentscope_sessions` 表 7 列结构见 §2 F2）
- 复现脚本序列：`/spike/ask`（#1）→ kill -9 + `/spike/ask?sessionId=survive-001`（#2）→ H2 `SHOW COLUMNS/GROUP BY`（#3）→ `/spike/hitl/ask?approve=true|false`（#4）→ `/mcp` raw JSON-RPC + `/spike/mcp/ask-proxy`（#5）→ `/agui/run`（#6）→ pom 版本切换 compile（#7）→ `grep -c "import io.agentscope" AgentPort.java`（#8）

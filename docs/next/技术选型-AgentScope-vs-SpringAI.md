# 技术选型：Java Agent 框架深度审计与终审（v2 深审版）

> **日期**：2026-11-18 ｜ **状态**：终审完成，待决策人拍板
> **方法**：应决策人要求做**多轮递进式深挖**——本轮 7 路专项法医审计（AgentScope Java 代码/Issue/churn 取证、LangChain4j agentic 成熟度取证、ADK Java+Koog 双审、五框架采用实证与舆情校准、MCP spec 对齐抽查、遗漏候选与治理风险猎捕、交叉验证自检轮），叠加前期 4 路调研与 4 次主对话直接核验，**累计约 15 轮检索分析、200+ 次抓取证源**（GitHub API/Releases/Issues/POM/官方文档/中英文社区）。结论分级：【代码】源码/POM 实证（高）【文档】官方文档实证（高）【第三方】社区转述（中）【推断】。
> **关联**：[产品方案](./产品方案.md) §9-D6 · [技术调研](./技术调研-agent框架与知识库演进.md)
> **取代**：本文 v1（"AgentScope vs Spring AI"两框架对比）内容已全部吸收并重构，文件名保留 legacy。

---

## 0. 结论速览

| 问题 | 终审答案 |
|------|----------|
| **推荐** | **AgentScope Java 2.0.5 为 AI 层主框架——已过 8/8 spike 门禁，定案**（2026-11-18，[spike 报告](./spike报告-AgentScope门禁验证.md)）**含四项产品化约束**（§7），裸采用不推荐 |
| **结论怎么变的** | 深审后推荐不变，**理由重写**：v1 说"能力清单领先"；v2 的真实逻辑是"**缺陷所有权最划算**"——三个候选都有真实缺陷，AgentScope 的缺陷（API churn、状态 bug 群）可用工程纪律对冲；LangChain4j 的缺陷（五项硬能力缺失）要 **9-17 人周自建**，对 2 后端+1 前端团队等于吞掉整个 M1 里程碑 |
| **最大反转** | Koog 从"中高可行"降级为**观察项**（近 30 天仅 2 commits、1.3.0 后 8 周无发版、Reddit 出现"JetBrains 已实质放弃 Koog"帖【第三方】）；两个"硬前提"被降权——MCP Server 自建是业界标准做法（非一票否决项）、durable 可外置 |
| **已排除** | Spring AI 2.x（决策人排除；舆情校准实为"分化"而非"平平"——采用面最广但 churn/文档/issue 响应三痛点实证，1633 open issues、中位关闭 87 天【第三方】）；ADK Java（Java 侧无 DB 会话持久化、HITL×持久化互斥、国产模型需自写适配，结构性缺口【代码】） |
| **回退线** | **LangChain4j + LangGraph4j**（图编排补充，2.1k★/1.9.9 活跃【代码】，单人维护不作主框架）；触发条件见 §10 |
| **准入** | 升级版 8 项 spike 门禁（§8），**含升级彩排**——专门测试已知 bug 面 |

---

## 1. 调研轮次声明（回应"调研 10 遍"）

| 轮次 | 内容 | 关键产出 |
|------|------|----------|
| R1-R3（前期） | Agent 框架格局 / RAG 演进 / 产品形态 三路并行 | Spring AI 2.x 原定调；MCP table stakes 确认 |
| R4（前期） | AgentScope Java 首轮 | v2 GA 2026-07-10、Boot 4.0.1 POM 实证 |
| R5-R6（主对话直接核验） | Spring AI agent 能力 / LC4j+ADK+Koog 格局 | 修正"同层竞争"误读为"层次差异" |
| R7 | **AgentScope 法医审计**（33 次取证） | MCP server 被官方 roadmap 排除（#1432）【代码】；2.0.4 删公共 API、2.0.5 改 SQL schema；状态缺陷群 #2581/#2173/#2773 |
| R8 | **LangChain4j 法医审计**（30+ 次取证） | agentic 模块 15 个月 beta（beta33）、持久化唯一实现是测试内存版；自建成本 9-17 人周 |
| R9 | **ADK Java + Koog 双审**（48 次取证） | ADK 结构性缺口实证；Koog 70+ artifact 能力面首次完整曝光 |
| R10 | **五框架采用实证与舆情校准**（26 次取证） | Koog 停滞信号；Spring AI 舆情="分化"；五框架均无独立第三方署名生产案例 |
| R11 | **MCP spec 对齐 + 需求矩阵抽查**（部分完成后配额受限） | Koog MCP SDK 0.11.1 = 2025-11-25 spec；其余矩阵格子由 R7-R9 补齐合成 |
| R12 | **遗漏候选 + 治理风险猎捕**（31 次取证） | LangGraph4j 纳入回退线；阿里生态向 AgentScope 收敛证据；两大硬前提降权重构 |
| R13 | **交叉验证自检轮**（本文 §5） | 7 组矛盾消解，两处推翻前论（Koog、MCP 一票否决） |

---

## 2. 五框架终审画像

### AgentScope Java 2.0.5（GA 线 2026-07-10 → 2.0.5 2026-11-14）
阿里通义实验室，Apache-2.0，6,386★/225 贡献者/近 30 天 **208 commits（五框架最高）**/月度发版。ReAct 内核 + Harness（workspace/memory/沙箱/subagents/Skills 四层/Plan Mode）；三态权限引擎（allow/approve/deny）；AgentStateStore JDBC 真实现（显式事务、乐观锁、方言抽象——**质量高于"接口预留"质疑**【代码】）。**深审发现的三块暗面**：① MCP server 被官方明确排除出 roadmap（#1432，维护者原话"falls outside AgentScope's roadmap"【代码】）；② GA 后 4 个月内 patch 版仍删公共 API（2.0.4）、改 SQL schema 与队列格式（2.0.5）——**接口与磁盘格式均未冻结，锁 2.0.x 未来 12 个月再遇 breaking 概率 60-75%**【推断】；③ 状态持久化缺陷群：#2581（SSE 断连丢状态）、#2173（state_data 无限增长）、#2773（AG-UI HITL 跨实例丢失）均 open【代码】。生产案例全部阿里系自述（FinXScope/物流/商旅）；独立第三方有深度实践者（掘金 16 条踩坑：Jackson2/3 双栈、Redis keyPrefix 清会话、SSE 语义陷阱）但无署名生产案例。bus factor 3-4 人；**战略锚点强**：阿里官方宣布 Spring AI Alibaba 内核将向 AgentScope 收敛、自身退为连接器（starter-agentscope 已上 Maven Central【代码】）。

### LangChain4j 1.23.0（1.0 GA 2025-05）
13,410★/444 贡献者——**生态最宽**（26 模型 provider、39 向量库、Boot 3/4 双 starter 专用 artifact【POM】）、发版纪律最好（月更 + 4 条 backport 线）、社区最活跃。**深审改写认知**：agentic 模块（Red Hat Mario Fusco 主导）**15 个月从未脱离 beta**（1.3.0-beta9 → 1.23.0-beta33），官方文档明文 experimental、维护者称"still heavily under rework"【文档】；**HITL 挂起-恢复语义完整但持久化无生产后端**——全仓库唯一 AgenticScopeStore 实现是测试目录里的内存版【代码】，durable 长任务 #4637 无维护者承诺；MCP server 仅 community stdio（不支持远程 HTTP）；**AG-UI 无**（#3998 open）、**Skills 无**。bus factor 单人（dliubarskyi 1,252 commits = 第二名 2.4 倍，Open Collective 小额赞助，历史上 0.36→1.0 有约 6 个月破坏性空窗【第三方】）。**若选它做主框架，需自建 9-17 人周**（持久化后端/durable 层/HTTP MCP server/AG-UI 编码/HITL 审批后台/多模态抽象）【代码+评估】。

### Spring AI 2.0.2（GA 2026-06-12）——已排除，留存校准
9,653★/410 贡献者。**舆情校准结论：不是"平平"，是"分化"**——采用侧最强（HN/dev.to 正面评价、VMware Tanzu 企业定位、Boot 4 主线主题）【第三方+官方】，工程侧三实证痛点：minor 版本间 breaking（横评直言【第三方】）、issue 积压（1,633 open、30 天关 19 开 62、中位关闭 87 天【第三方】）、Advisors 文档薄到"只能读集成测试"【第三方】。排除维持有效：定位是应用级 AI 工程层，Agent 运行时能力（durable/HITL/权限/沙箱/Skills）本就要自研——这与我们的产品形态不匹配，与舆情无关。

### Google ADK Java 1.14.0（GA 2026-03-30）——不选
1,772★/79 贡献者（**前两名是 Google bot**【代码】）。结构性缺口三连【代码/文档】：① Java 侧无 DatabaseSessionService（PR #700 冲突未合并已搁置，唯一持久化后端是 Vertex AI/Firestore 云端——违反不出域）；② tool confirmation（HITL）与持久化互斥；③ 国产模型需自写 ~50-80 行 adapter 或引入 LiteLLM 代理（新增中间件）。投入重心在 Gemini Enterprise Agent Platform。**若未来绑定 Gemini 生态再评估。**

### Koog 1.3.0（稳定线 2026-05）——降级为观察项
4,662★/125 贡献者。**能力面被深审翻案**：70+ Maven artifact（repo1 实证）——DashScope/DeepSeek 原生客户端（β）、JDBC checkpoint 持久化、MCP client+server 模块、Spring Boot starter + **Spring AI 2.0 starters**、OTel/Langfuse 导出器、agentskills.io 支持，文档 Kotlin/Java 双标签【代码】——纸面能力五框架第二。**但治理证据一票压制**：近 30 天 **2 commits**、0 issue 关闭，1.3.0（2026-09-24）后 8 周无发版（此前空窗从未超 6 周），develop 最新 commit 停在 10-28【代码】；Reddit r/Kotlin 出现《JetBrains has effectively abandoned Koog》帖【第三方】；无 1.4 roadmap。**判定：观察——除非 2026-12 前出现 1.4 发版或官方 roadmap，否则不进入候选**。

---

## 3. 十项硬需求 × 五框架证据矩阵

| # | 需求 | AgentScope 2.0.5 | LangChain4j 1.23 | Spring AI 2.0 | ADK Java 1.14 | Koog 1.3.0 |
|---|------|------------------|------------------|---------------|---------------|------------|
| ① | 国产模型客户端 | **有（最强）**：DashScope 原生 + DeepSeek/GLM/Kimi/MiniMax 专属适配 + Ollama；embedding 4 实现 + 多模态 3 Block【代码】 | 有：26 provider（DashScope/ZhiPu/ChatGLM/Qianfan/DeepSeek-OpenAI 兼容）；Kimi 缺席；流式容错有劣评【文档+第三方】 | 有：OpenAI 兼容 + 多家 + 模型路由 | 部分：仅 Gemini+Claude 开箱；LiteLLM 代理或自写 adapter【代码】 | 有：DeepSeek/DashScope 原生（β）+ OpenAI 兼容端点【代码】 |
| ② | durable 断点恢复（自有 MySQL/PG） | **有（带已知缺陷）**：JdbcAgentStateStore 真实现（事务/乐观锁）；#2581/#2173/#2773 未解【代码】 | **部分**：checkpoint+恢复架构有，唯一实现是测试内存版；#4637 无承诺【代码】 | 无：需配 Temporal | **无**：Java 无 DB 持久化（PR#700 死）【代码】 | 有：persistence-jdbc（β）；非序列化值**静默跳过** checkpoint【文档】 |
| ③ | HITL 挂起-恢复（与持久化兼容） | **有**：三态权限引擎一等公民 + 中断/恢复；#2773 跨实例丢状态（单实例规避）【代码】 | 部分：SuspendedResponse 链式恢复；无超时/无收件箱【文档】 | 无内置 | **部分且互斥**：confirmation 与持久化不兼容【文档】 | 无内建（#2064 open）；checkpoint 自建可行【代码】 |
| ④ | MCP Client（三传输） | 有：stdio/SSE/Streamable HTTP + allowlist + durable-mcp【代码】 | 有：三传输 + 过滤【文档】 | 有：注解式 + client | 有：McpToolset【文档】 | 有：stdio/SSE（Streamable HTTP 在 β；SDK 0.11.1=**2025-11-25 spec**）【代码】 |
| ⑤ | MCP Server（远程 Streamable HTTP） | **无（官方排除 #1432）→ 自建** | 部分：community stdio only【文档】 | **有**：@McpTool 注解 | 无（Java 侧） | 部分：agents-mcp-server（β）【代码】 |
| ⑥ | AG-UI 前端事件 | **有（独家）**：~40 类完整映射 + starter + CopilotKit 示例【代码】 | 无：#3998 open | 无 | 无（社区桥） | 无：#574 open |
| ⑦ | Agent Skills | **有**：四层体系 + Git/MySQL/PG 仓库【代码+文档】 | 无 | 无（社区实现） | 有：agentskills.io 规范 | 有：v1.2.0 规范支持 |
| ⑧ | 沙箱 | 有：8 种后端【代码】 | 无 | 无 | 部分：ContainerCodeExecutor（v1.7.1+） | 无 |
| ⑨ | OTel 可观测 | 有：Tracer SPI + OTLP + Studio（可选） | 有：AgentMonitor + HTML 报告 | 有：Micrometer/OTel GenAI 原生 | 有：GlobalOpenTelemetry | 有：OTel + Langfuse/DataDog 导出器 |
| ⑩ | 多 agent/subagent | 有：agent_spawn/agent_send + A2A 双端 + Plan Mode | 有：supervisor/GOAP/Debate 模式广、语义收敛中 | 有：Task 子代理 + 5 workflow 模式 | 有：层级 + A2A；workflow 实验性 | 有：graph/subgraph/planner + A2A |

**MCP 2026-07-28 spec 对齐**：五框架全部锚定 2025-11-25 spec，无一迁移（MCP Java SDK 落后一版【代码】）——**这是共享的 2027 路线项，不构成候选间差异**。迁移成本排序（依赖越薄越便宜）：自建 SDK 层 < LangChain4j < AgentScope ≈ Spring AI < Koog（β 模块双轨）【推断】。

---

## 4. 治理与活力定量快照（2026-11-17/18 GitHub API）

| 指标 | AgentScope | LangChain4j | Spring AI | ADK Java | Koog |
|------|-----------|-------------|-----------|----------|------|
| Stars | 6,386（14 个月，**增速异常值**） | **13,410** | 9,653 | 1,772 | 4,662 |
| 近 30 天 commits | **208** | 185 | 83 | 159 | **2** ⚠️ |
| 近 30 天 issue 关 | 191 | 41 | 19 | 13 | **0** ⚠️ |
| Open issues | 989（bug 占 47.6%） | 1,133 | **1,633**（中位关闭 87 天） | 120 | 268 |
| Bus factor | 3-4 人（阿里在职） | **1 人**（+Red Hat 主导 agentic） | Broadcom 官方团队 | Google（重心在 Gemini Ent.） | **信号恶化** |
| 生产案例 | 阿里系自述 3+ | 无具名 | 官方企业叙事 | 无具名 | JetBrains 客户页 1（Oppex） |
| 战略锚 | **阿里 Java 生态向其收敛（SAA 官宣）** | Open Collective + Red Hat 间接 | Spring 官方主线 | Gemini 平台引流件 | 待 1.4 验证 |

**统一负面事实**：五个框架**均无独立第三方署名的公开生产案例**——这一条不构成候选间差异，只说明"生产背书"整个 Java Agent 运行时层都还年轻，必须以自己的 spike 与灰度承担验证成本。

---

## 5. 关键矛盾消解记录（自检轮，两处推翻前论）

| # | 矛盾 | 裁决 |
|---|------|------|
| 1 | v1："MCP Server 缺位 = 一票否决" vs R12："自建是业界标准做法" | **推翻 v1**。官方 MCP Java SDK 是标准独立路径（Spring AI 的 server 也是其封装；2026-04 主流教程演示的普遍做法就是官方 SDK 自建、与框架解耦）。AgentScope 的排除是范围决策非能力缺口。降级为"1-2 人周一次性自建成本，且该资产不随框架更换作废" |
| 2 | v1："AgentScope 内建 durable，免 Temporal" vs R7："状态缺陷群" | **部分推翻**。JDBC 实现质量高，但 #2581/#2173/#2773 是真实未解缺陷。处置：产品语义状态（任务/审批/引用）落**自有表**为 source of truth，框架状态只作恢复优化——缺陷从"命门"降为"性能/运维问题"，且获得逃生通道 |
| 3 | R9："Koog 中高可行" vs R10/R12："实质停滞" | **推翻 R9 的判定**（能力审计先于治理数据完成，证据时序导致）。治理证据一票压制，降级观察项 |
| 4 | "AG-UI 高质量实现" vs "#2773 丢 HITL 状态" | 两者并存不矛盾：事件映射完整、单实例 HITL 可用、**多实例 resume 破损**。写入约束：M0-M1 单实例部署（本就沿 2.x 单实例交付形态） |
| 5 | "13+ 阿里部门" vs 取证不可复现 | 降级为"阿里系自述案例存在（FinXScope/物流/商旅），13+ 数字不可考"。反正五框架都没有独立案例，此项不影响排序 |
| 6 | GraalVM <100ms 冷启动宣称 vs 仓库 0 配置 | **纯文档宣称，无代码支撑**。与我们 fat-jar 交付无关，不采信也不受影响 |
| 7 | 用户判断"Spring AI 社区平平" vs R10 校准"分化" | 如实呈现：采用面最广 + 工程痛点实证并存。**排除决定维持有效**（定位不匹配是主因，舆情只是侧证），但记录校准事实，避免决策依据失真 |

---

## 6. 权重重构与加权决策矩阵

R12 的逆向检查改变了选型题干：两个原"硬前提"（MCP 双向内建、durable 内建）都可框架外解决 → **选型题从"能力清单对比"变为"缺陷所有权与纪律税对比"**。权重重排：

| 权重项 | 占比 | 为什么 |
|--------|------|--------|
| W1 API 变更纪律（升级税） | 25% | 决定 2-3 年累计工程成本，深审发现的主区分项 |
| W2 治理/单点/弃坑风险 | 20% | Koog 教训：能力再好，停滞即出局 |
| W3 硬能力覆盖（§3 矩阵） | 25% | 买 vs 建的差价 |
| W4 状态可导出/逃生通道 | 15% | "框架疲劳"时代的保命符 |
| W5 团队与交付契合 | 15% | 中文文档/Boot 4/单 Jar/招聘 |

**加权得分（1-5 制）**：

| 候选 | W1×25% | W2×20% | W3×25% | W4×15% | W5×15% | **总分** |
|------|--------|--------|--------|--------|--------|----------|
| **AgentScope 2.0.5** | 2（0.50） | 4（0.80） | 4.5（1.13） | 3（0.45） | 4.5（0.68） | **3.55** |
| LangChain4j 1.23 | 3（0.75） | 2.5（0.50） | 2.5（0.63） | 4.5（0.68） | 4（0.60） | **3.15** |
| Koog 1.3.0 | 3.5（0.88） | 1（0.20） | 4（1.00） | 3.5（0.53） | 2.5（0.38） | **2.98** |
| ADK Java 1.14 | 3（0.75） | 3.5（0.70） | 2（0.50） | 3（0.45） | 2（0.30） | **2.70** |

差距是真实的但不悬殊（3.55 vs 3.15）——**因此推荐必须是"带条件包"的推荐，而不是裸推荐**。

---

## 7. 最终建议：带七项架构条件的 AgentScope 路线

### 7.1 决定性论证

1. **买 vs 建（3 人团队算术）**：LangChain4j 路线需 9-17 人周自建（§2）——按 2 后端计，**等于吃掉 M1 里程碑的 1-2 个月**；AgentScope 把同样的能力（durable/HITL/权限/Skills/AG-UI/subagent/沙箱）以真代码交付【R7/R8 交叉实证】。
2. **churn 风险在两条路线都存在**：LangChain4j 的 agentic 模块本身是 15 个月 beta 且"heavily under rework"——选它做主框架，**API 稳定性税一分不少，还要额外付自建成本**；AgentScope 的 churn（60-75% 年内破坏概率）可用锁版本 + 防腐层对冲。
3. **战略锚点唯一**：阿里 Java 生态官宣向 AgentScope 收敛（SAA 退为连接器）【官方】，208 commits/30 天是五框架最高动能【代码】——被弃坑的先验概率显著低于单人维护或停滞项目。
4. **国产模型与 AG-UI 两项无对手**：DeepSeek/GLM/Kimi/MiniMax 专属适配 + AG-UI 独家完整实现，都是我们的产品直接需求。

### 7.2 七项架构条件（与框架同权重，缺一不推荐采用）

| # | 条件 | 化解什么 |
|---|------|----------|
| C1 | **防腐层（ACL）**：自有 `AgentPort` 接口族封装 ReActAgent/Harness/AgentStateStore/MCP client，产品代码零直接 import 框架类型（沿 2.x port 风格） | 60-75% 年内 breaking 概率；框架可替换性 |
| C2 | **产品状态自有化**：任务、审批收件箱、引用、缺口等**产品语义状态落自有表（source of truth）**；框架 session 状态只作 agent 恢复优化层 | #2581/#2173/#2773 缺陷群；逃生通道 |
| C3 | **MCP Server 自建**：用官方 MCP Java SDK（io.modelcontextprotocol.sdk）独立薄模块暴露 search/qa/fetch_chunk——框架无关资产，换框架不作废 | #1432 roadmap 排除；2027 spec 迁移也只动这一个模块 |
| C4 | **锁 2.0.5 + 升级彩排**：CI 里维护"升级分支"，每个新 2.0.x 发布先在彩排分支跑 golden set 回归再决定跟进；2.1-BETA 线不碰 | patch 版夹带 schema/行为变更史（2.0.4/2.0.5 实证） |
| C5 | **单实例约束（M0-M1）**：HITL/AG-UI 按单实例设计；多实例水平扩展是 M3 议题（沿 2.x 单实例交付形态，本无冲突） | #2773 跨实例丢 HITL |
| C6 | **缺陷盯防清单**：#2581/#2173/#2773/#3444 四个 issue + state_data 表增长监控 + 每季度治理复审（commit 动能/发版节奏/SAA 动向） | 缺陷群恶化或项目转向的早期信号 |
| C7 | **退出预演**：写好触发条件（§10）与"AgentPort 之下换 LangChain4j + LangGraph4j"的迁移路径文档——能退出的采用才敢深入 | 战略锚点失效风险 |

### 7.3 反方案诚实陈述（什么情况下该选 LangChain4j）

如果未来产品定位收缩为"AI 是挂件的传统应用"、团队扩到 5+ 后端愿意自建运行时、或对"阿里系框架"有合规/采购硬约束——LangChain4j 的薄抽象 + 最宽生态 + 最易逃生是更优解。**当前前提（AI 原生产品、3 人团队、Agent 即产品本体）下不成立。**

---

## 8. 升级版 Spike 门禁（8 项，1-2 周，全绿才定案）

1. Boot 4 + `agentscope-spring-boot-starter` 2.0.5 启动，ReActAgent 流式工具调用跑通
2. **断点恢复攻击测试**（打 #2581 面）：深度研究任务执行中 kill 进程 → 重启 → 同 sessionId 恢复续跑，验证 JDBC store（PG 与 MySQL 各一遍）
3. **状态增长观测**（打 #2173 面）：跑 50 轮会话，监控 agentscope_sessions 尺寸曲线
4. **HITL 单实例审批流**（打 #2773 面）：权限引擎 approve 挂起 → 前端确认 → 恢复执行，含超时路径
5. **MCP 双向**：AgentScope client 连外部 server（工具 allowlist）；官方 SDK 自建 server 暴露 `search` 工具，外部 MCP 客户端调用打通
6. **OTLP → 自部署 Langfuse** 全链路可见 + **AG-UI 事件流到 Vue** 前端渲染（含工具调用事件）
7. **升级彩排**：spike 代码从 2.0.4 升 2.0.5，记录全部破坏点，反推 ACL 设计
8. **ACL 落地样例**：AgentPort 封装一 agent + 一 store 实现，验证产品代码零框架 import

**回退动作**：任一项不可行且无 workaround → 冻结 AgentScope 路线，启用 LangChain4j + LangGraph4j 回退线（预算 9-17 人周自建，重新排 M1 里程碑）。

---

## 9. 风险登记册（终版 Top 10）

| # | 风险 | 等级 | 对冲 |
|---|------|------|------|
| 1 | 2.0.x 再发破坏性变更（概率 60-75%） | 高 | C1 ACL + C4 锁版本彩排 |
| 2 | 状态持久化缺陷群在生产放大 | 高 | C2 自有状态 + C5 单实例 + C6 盯防 |
| 3 | 框架被弃坑/战略转向 | 中 | C7 退出预演；季度复审 SAA/commit 动能 |
| 4 | 团队 Harness/Middleware/事件流学习成本 | 中 | M0 只用 ReAct 内核最小面；spike 8 即练兵 |
| 5 | Jackson2/3 双栈与自有栈冲突 | 中 | 提前 Bean 调和（掘金 16 坑清单入 spike checklist） |
| 6 | 无独立生产案例，验证成本自担 | 中 | 8 项门禁 + M1 内灰度 + 评测闭环护栏 |
| 7 | MCP 2027 spec 迁移 | 低 | C3 自建模块隔离（五框架共享问题） |
| 8 | 阿里生态三线摇摆 | 低 | 季度复审；官方收敛方向当前利好 |
| 9 | Studio/运维面组件 | 低 | 生产默认关 |
| 10 | 文档滞后（事件数 28 vs 32 口径） | 低 | 以代码为准；ACL 接口文档化 |

---

## 10. 退出准则与复审节奏

**触发即启动回退评估**（任一满足）：
- AgentScope Java 连续 2 个季度 commit 动能 < 50/月，或宣布并入 Python 线/停止 Java 维护
- 2.0.x 稳定线再出现 ≥3 次公共 API 删除或 schema 变更且无迁移路径
- #2581/#2173/#2773 在两个 minor 版本内未修复且在生产复现
- 阿里官宣 SAA/AgentScope 战略合并方向反转

**节奏**：每季度一次 30 分钟复审（C6 清单）；每次 2.1.x GA 做一次升级彩排再决策。

---

## 11. 版本记录

| 版本 | 日期 | 说明 |
|------|------|------|
| v1 | 2026-11-17 | AgentScope vs Spring AI 两框架对比（已被本文吸收） |
| v2 | 2026-11-18 | 深度审计终审版：15 轮调研、5 框架法医审计、十项硬需求矩阵、矛盾消解（两处推翻前论）、权重重构与加权矩阵、带七项条件的最终建议、8 项升级版 spike 门禁 |
| v2.1 | 2026-11-18 | **Spike 门禁 8/8 通过，路线定案**（[spike 报告](./spike报告-AgentScope门禁验证.md)）：新增四项产品化约束（F1 会话装配层/F2 上下文压缩/F3 MCP client 本地工具包装/F4 每请求独立 agent 实例）；实锤 McpTool bridge 卡死 bug 及 workaround；AgentPort 防腐层零 import 验证 |

## 12. 主要来源（深审轮）

- AgentScope Java：[仓库](https://github.com/agentscope-ai/agentscope-java) / [Releases 逐版 changelog](https://github.com/agentscope-ai/agentscope-java/releases) / [#1432 MCP server roadmap 表态](https://github.com/agentscope-ai/agentscope-java/issues/1432) / [#2581](https://github.com/agentscope-ai/agentscope-java/issues/2581) [#2173](https://github.com/agentscope-ai/agentscope-java/issues/2173) [#2773](https://github.com/agentscope-ai/agentscope-java/issues/2773) / [starter POM](https://repo1.maven.org/maven2/io/agentscope/agentscope-spring-boot-starter/2.0.3/agentscope-spring-boot-starter-2.0.3.pom) / [v2 文档](https://java.agentscope.io/v2/en/intro) / [SAA 收敛官宣](https://java2ai.com/blog/saa-agentscope-announcement) / [FinXScope 案例](https://java.agentscope.io/v2/zh/blogs/usecases/finxscope) / [掘金 16 坑实录](https://juejin.cn/post/7700647882466394154)
- LangChain4j：[agentic maven-metadata（beta33 铁证）](https://repo1.maven.org/maven2/dev/langchain4j/langchain4j-agentic/maven-metadata.xml) / [agents 教程（experimental 声明）](https://docs.langchain4j.dev/tutorials/agents) / [#4637 durable 请求](https://github.com/langchain4j/langchain4j/issues/4637) / [Boot4 starter](https://central.sonatype.com/artifact/dev.langchain4j/langchain4j-spring-boot4-starter/1.19.1-beta29) / [社区踩坑](https://juejin.cn/)
- Koog：[Releases](https://github.com/JetBrains/koog/releases) / [develop commits API（10-28 后无提交）](https://api.github.com/repos/JetBrains/koog/commits?sha=develop) / [Reddit 放弃论帖](https://www.reddit.com/r/Kotlin/comments/1xbgdt2/jetbrains_has_effectively_abandoned_koog) / [Maven artifact 目录](https://repo1.maven.org/maven2/ai/koog/)
- ADK Java：[1.0 官宣](https://developers.googleblog.com/announcing-adk-for-java-100-building-the-future-of-ai-agents-in-java) / [adk.dev sessions](https://adk.dev/agents/sessions/) / [PR#700](https://github.com/google/adk-java/pulls/700)
- 舆情与采用：[codewiz 横评 2026-05](https://codewiz.info/blog/java-ai-agent-frameworks-2026) / [howtodoinjava 2026-10](https://howtodoinjava.com/ai/java-ai-frameworks-compared) / [levelup When to Leave Spring AI](https://levelup.gitconnected.com/multi-agent-orchestration-on-the-jvm-when-to-leave-spring-ai-b6ce99164c7e) / [dev.to Spring AI 长评](https://dev.to/sayed_ali_alkamel/spring-ai-the-senior-devs-honest-take-on-javas-ai-moment-2g9c) / [Ken Kousen 升级翻车](https://kenkousen.substack.com/p/tales-from-the-jar-side-bonjour-from)
- 其他候选：[LangGraph4j](https://github.com/langgraph4j/langgraph4j) / [SAA 版本说明](https://java2ai.com/docs/versions) / [MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) / [DBOS durable](https://www.dbos.dev/blog/durable-execution-crashproof-ai-agents) / [Temporal durable agents](https://temporal.io/blog/manetu-the-thread-is-the-workflow)

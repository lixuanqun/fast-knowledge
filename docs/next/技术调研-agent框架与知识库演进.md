# 技术调研：Agent 框架与知识库演进

> **调研日期**：2026-11-17（三路并行网络调研，一手来源优先，每条关键结论附来源）
> **服务对象**：3.0 产品方案（[产品方案.md](./产品方案.md)）与后续技术架构设计
> **方法说明**：① Agent 框架与协议生态；② RAG/知识库底层技术演进；③ 知识库产品形态演进。市场规模等数字多为第三方/自媒体口径，投标决策前需另行校准。

---

## 0. 结论速览

| 领域 | 2026 年主流 | 我们 3.0 的决策 |
|------|------------|----------------|
| Agent 框架 | 图编排/handoffs 收敛为"代码优先 + durable execution"；OpenAI 弃用可视化 Builder 佐证 | **Spring Boot 4 + Spring AI 2.x 骨架**（辅 LangChain4j），长任务用 Temporal Java SDK 做 checkpoint；不换栈 |
| 协议 | **MCP 是事实标准**（NSA/CISA 2026-06 指南背书）；AG-UI 1.0（2026-09）成为 agent→前端事件流准标准；A2A 官宣热、落地浅 | **MCP 双向原生**（Server + Client）提前到 M1；前端事件流采用 AG-UI 事件模式；A2A 暂缓 |
| RAG 范式 | "RAG 已死"收敛为**路由式共存**：检索仍是私有知识库骨架，context engineering 取代 prompt engineering 成主导话语 | 混合检索 + 权限过滤内嵌两路检索分支，作为产品底座不动摇 |
| 检索增强 | Contextual Retrieval 是最高 ROI 标配；late interaction（ColBERT/ColPali）存储 5-10 倍、非默认 | 上下文化分块继承自 2.x 设计，M0 即内建 |
| Deep Research | Open Deep Research / gpt-researcher 模式成熟：问题分解→并行子检索→结构化大纲→全程 chunk 级引用 | M1 做成产品功能，限制 2-3 轮迭代 |
| GraphRAG | 轻量实体-关系图 + 混合检索覆盖多数需求；重型社区摘要仅适合分析报告类 | 沿用 2.x 轻量思路（1-2 跳 + 统一融合），不引入 Neo4j 重型管线 |
| 文档解析 | **Docling 为默认开源选择，MinerU/VLM 后端处理扫描件**；云解析 API 数据出域不可接受 | 解析管道换代：Docling 为主 + VLM 双级路由，Tika 退役 |
| 重排器 | 本地 cross-encoder 完全成熟：bge-reranker-v2-m3 默认、Qwen3-Reranker-0.6B 质量档；**必须 A/B 对拍无重排基线** | 本地重排 M1 落地，进评测门禁 |
| 记忆 | Mem0/Zep/Letta 榜单互刷属营销叙事；cross-session 记忆是助手差异化而非检索必需件 | 自研轻量（会话内记忆 + 用户偏好摘要），不引入外置记忆服务 |
| 向量库 | 单机私有化共识：pgvector / Qdrant 单机；Milvus 分布式 overkill | **新增决策点 D8**（PG+pgvector vs MySQL+Lucene vs Qdrant），技术架构设计时定案 |
| 评测 | 自建金标集 + RAGAS 指标 + promptfoo/DeepEval CI 回归；检索与生成分段评测 | 评测门禁继承并升级，M1 第一项落地 |
| 产品形态 | 全行业军备竞赛"agent 执行力"；**知识运营闭环（验证/缺口/冲突）全市场无人做**——结构性空位确认 | 差异化卡位不变且被证实；必须跟进的 table stakes 清单见 §4.1 |

---

## 1. Agent 框架与协议生态

### 1.1 主流框架格局（2025-2026）

- **LangGraph / LangChain 1.0**：2025-10-22 官宣 1.0（[官方博客](https://www.langchain.com/blog/langchain-langgraph-1dot0)）。LangGraph 定位底层编排层，内建 **durable execution**（checkpoint、持久化、流式、human-in-the-loop、记忆）；LangChain 1.0 提供 `create_agent` + middleware 高层 API。LangGraph Platform 2025-05 GA，2025-10 更名 **LangSmith Deployment**，免费档含自托管部署（[changelog](https://docs.langchain.com/langsmith/changelog)）。
- **OpenAI Agents SDK**：2026-04-15 发布"next evolution"更新。关键信号：**AgentKit 的可视化 Agent Builder 2026-06-03 宣布弃用、2026-11-30 关停**，官方指定 Agents SDK 为迁移路径（[deprecations](https://developers.openai.com/api/docs/deprecations)）——代码优先（handoffs/subagents）路线胜出。
- **Google ADK**：Python 1.0 GA 2025-05；**Java 1.0 GA 2026-03-30**（[官方博客](https://developers.googleblog.com/announcing-adk-for-java-100-building-the-future-of-ai-agents-in-java)），2026-10 扩展至五语言；代码优先，配套 Gemini Enterprise Agent Platform。
- **Microsoft Agent Framework**：2025-10-01 公开预览，合并 Semantic Kernel 与 AutoGen（AutoGen 转维护模式）（[官宣](https://devblogs.microsoft.com/foundry/introducing-microsoft-agent-framework-the-open-source-engine-for-agentic-ai-apps)）；2026-02 传 RC（来源较弱，未官宣 GA）。
- **CrewAI / PydanticAI / Mastra**：CrewAI 走企业平台化；PydanticAI 1.0 GA 2025-09，**V2 2026-06-23 稳定**，durable execution 支持 9 种引擎（Temporal、DBOS、Restate 等，[官方文档](https://pydantic.dev/docs/ai/capabilities/durable_execution/overview)）；TS 生态 Mastra 1.0 于 2026-01 稳定。

**小结**：编排范式已收敛——图编排（LangGraph）与 handoffs（OpenAI）并存，但都归于**代码优先 + 框架内建持久化状态**；生产级标配 = durable execution + human-in-the-loop + OTel 可观测。

### 1.2 Java/JVM 生态（对我们最重要）

- **Spring AI 2.0.0 GA（2026-06-12）**：基线 **Spring Boot 4.0/4.1 + Framework 7**；MCP Java SDK 2.0（对齐 2025-11-25 spec），Streamable HTTP 默认传输，`@McpTool/@McpResource/@McpPrompt` 注解式 MCP；工具调用循环升级为一等 Advisor（含工具渐进披露、结构化输出自纠错）；OAuth2 安全、Micrometer/OTel 指标齐备；AgentSkills spec 的 Spring AI 原生实现由社区项目 spring-ai-agent-utils 提供（[官方博客](https://spring.io/blog/2026/06/12/spring-ai-2-0-0-GA-available-now)）。1.1 GA（2025-11-12）已把 MCP 列为头号特性。
- **LangChain4j**：1.0 GA 2025-05，月度发版，2026 年新增 agentic 模块；Spring Boot 3/4 双 starter（[docs](https://docs.langchain4j.dev/tutorials/spring-boot-integration)）。LangGraph4j 为独立社区图编排项目。
- **Embabel**（Rod Johnson）：1.0 GA 2026-07，基于 Spring AI，GOAP 规划（[danvega](https://www.danvega.dev/blog/embabel-1-0-ga)）。
- **Spring AI Alibaba**：1.0 GA 2025-06，1.1.x 持续更新，图编排 + 人工介入；阿里另有 AgentScope Java 2.0（2026-06）。Koog（JetBrains）可关注。

**结论**：Java 做生产级 Agentic RAG 在 2026 年已是一等公民路线，主流选择是 **Spring AI 2.x（辅以 LangChain4j）**，无需为 Agent 能力换 Python 栈。

### 1.3 协议与互操作标准

- **MCP**：最新 spec **2026-07-28**，自发布以来最大修订（[官方博客](https://blog.modelcontextprotocol.io/posts/2026-07-28)）：协议核心**无状态化**（废除 session 握手）、多轮请求 MRTR、header 路由、列表结果可缓存、OAuth 强化（DCR 弃用转向 CIMD）、Tasks 转扩展、Roots/Sampling 弃用、旧 HTTP+SSE 传输弃用（12 个月过渡）。TS/Python/Go/C# SDK 同步；**Java SDK 落后一版，Spring AI 2.0 仍锚定 2025-11-25 spec**（来源冲突点，如实标注）。NSA/CISA 2026-06 指南称 MCP 为 AI Agent 通信"事实标准"。
- **A2A**：2025-06 捐赠 Linux 基金会，2026-04 官宣 150+ 组织、v1.0 spec；社区分析（2026-03）认为真实落地慢于声势——"官宣热、落地中"。
- **AG-UI**：2026-09-30 发布 1.0 稳定版（[CopilotKit](https://www.copilotkit.ai/blog/ag-ui-1.0)），Microsoft Agent Framework 已官方集成；事件式协议定义 agent→前端流式与状态同步，是 **Agent 事件流到前端的准标准**。
- **Agent Skills**：Anthropic 2025-10 开源，2026-10-22 捐赠 Agentic AI Foundation（[官宣](https://www.anthropic.com/news/donating-agent-skills-to-the-agentic-ai-foundation)）；第三方称 70+ 平台采用；MCP 2026 spec 明确互补定位：**MCP=传输层，Skills=知识封装格式**。

**结论**：2026 年知识库产品"MCP-native" = 对外作 **MCP Server**（检索/问答/文档 API 供 Copilot 与其他 Agent 调用）+ 对内作 **MCP Client**（消费外部工具），并用 Agent Skills 打包写作/巡检流程知识。

### 1.4 可观测与评测

- **OTel GenAI 约定**：`gen_ai.*` 覆盖 LLM 调用、Agent 编排与 MCP 工具调用；截至 2026 年整体仍偏 Experimental，部分属性随 v1.43.0（2026-07）稳定。
- **Langfuse**：开源可自部署，原生接收 OTLP，是私有化场景首选 tracing 后端（[集成文档](https://langfuse.com/integrations/native/opentelemetry)）。
- **LiteLLM**：主流 LLM 网关，OTel 输出 GenAI semconv 兼容 trace。

---

## 2. RAG 与知识库技术演进

### 2.1 范式之争："RAG 已死"的 2026 结论

主流工程界结论已稳定：**RAG 未死，而是被吸收进 context engineering**（Karpathy 2025-06 提出，2026 年成企业 AI 主导话语）。Qdrant 2026-08 给出量化边界：长上下文仅在"小而稳定（约 <200K token/500 页）、全文综述类问题、缓存可摊薄成本"时占优；语料超窗口、内容频繁更新、需权限过滤和可引用来源时 RAG 不可替代（[Qdrant](https://qdrant.tech/articles/rag-is-dead)）。企业实证共识：检索仍是私有知识库骨架（[Atolio](https://www.atolio.com/blog/enterprise-rag-guide)）。

### 2.2 Agentic RAG 与 Deep Research

- 主流模式：查询规划/改写、self-corrective（检索质量自评→重查）、多 agent 分工（planner + 并行 sub-researcher + writer）。**生产团队普遍限定 2-3 轮迭代**，不做无界循环。
- 产品形态：OpenAI Deep Research（2025-02）是品类基准；开源实现以 **LangChain Open Deep Research（2025-07 起持续演进）与 gpt-researcher** 为主流，2026-08 横评认为前者维护最活跃（[digitalapplied](https://www.digitalapplied.com/blog/open-source-deep-research-agents-2026-guide)）。
- 生产标准做法：问题分解→并行子检索→结构化大纲→带引用报告；**引用管理（每条结论溯源到 chunk）已是企业验收硬要求**。

### 2.3 分块与检索增强

- **Contextual Retrieval**（Anthropic，LLM 为每个 chunk 生成上下文前缀）：2026 年被视为最高 ROI、最可预期的标配升级；**late chunking**（Jina）为互补路线（[对比 arXiv:2504.19754](https://arxiv.org/pdf/2504.19754)）。语义分块降级为基线可选项。
- **Late interaction（ColBERT/ColPali）**：主流向量库已有原生支持（Elastic、Weaviate、LanceDB），但存储成本 5-10 倍；企业文本知识库仍以单向量+稀疏混合为主（[Elastic](https://www.elastic.co/search-labs/blog/late-interaction-model-colpali-scale)）。ColPali 视觉检索对扫描件密集语料"值得试点"而非标配。

### 2.4 GraphRAG

2026 年格局分层明确：Microsoft GraphRAG（全量抽取+社区摘要）仍是全局摘要类问题的参考实现但索引昂贵；LazyGraphRAG 解决成本；**LightRAG 轻量开源代表，Neo4j 成事实生产后端**，2026-10 Microsoft Agent Framework 官方提供 Neo4j Context Provider（[MS Learn](https://learn.microsoft.com/en-us/agent-framework/integrations/by-component/context-providers/neo4j)）。生产实证：图增强对**多跳/跨文档关联**有价值，对单点事实收益有限——**轻量图（实体-关系表）+ 混合检索已覆盖多数需求**，重型社区摘要仅适合分析报告类产品（[生产实践分析](https://www.paperclipped.de/en/blog/graph-rag-production)）。→ 验证了我们 2.x 轻量路线的正确性。

### 2.5 记忆系统

Mem0（drop-in 记忆层）、Zep（Graphiti 时序知识图谱）、Letta（自编辑记忆）三哲学并存；厂商互刷榜单属营销叙事，社区实证认为记忆层"demo 之外常不够用"（[对比综述](https://medium.com/asymptotic-spaghetti-integration/from-beta-to-battle-tested-picking-between-letta-mem0-zep-for-ai-memory-6850ca8703d1)）。对知识库产品的判断：**cross-session memory 是助手差异化功能而非检索必需件**；私有化场景里外置记忆层（多为 Python 服务）引入成本高于收益，"会话内记忆 + 用户级偏好摘要"自研即可。

### 2.6 文档理解管道

- **Docling**（MIT、本地运行、可插拔 OCR 后端、表格/版面强）成为企业 RAG 默认开源选择；**MinerU** 在扫描件/学术文档最强且已集成 VLM 解析；Marker 快而稳；LlamaParse/Reducto 云 API 精度略优但数据出域，**不适合私有化**（[解析器横评 2026](https://agentscamp.com/guides/comparisons/best-document-parsers-for-rag-2026)）。
- **VLM vs 传统 OCR**：主流是两级路由——文本层 PDF 走传统解析，扫描件/复杂表格走本地 VLM（MinerU VLM 后端、olmOCR）。

### 2.7 向量库与检索基础设施

单机/无 K8s 私有化 2026 共识：**pgvector**（数据主权最简单，万级到十万级文档绰绰有余）、**Qdrant**（Rust 单二进制，过滤与延迟优秀）；Milvus 定位分布式大规模，单机 overkill（[对比 2026](https://redis.io/blog/best-open-source-vector-databases-comparison)、[Iternal](https://iternal.ai/insights/best-vector-databases-2026)）。若 ES 已在栈内，其 dense_vector + BM25 + RRF 可省独立向量库。

### 2.8 评测

RAGAS（RAG 专项指标）+ DeepEval（CI 集成最广）+ promptfoo（YAML 驱动、检索与生成分段评测）+ LangSmith（生产观测）分层组合是 2026 标准打法（[基准](https://aiml.qa/llm-evaluation-framework-benchmark-2026)）。生产实证做法：自建 100-300 条真实金标集 + CI 回归 + 线上 trace 抽检；注意 LLM-judge 的 token 成本，开源框架缺治理层。

### 2.9 重排器

本地重排 2026 年完全成熟：**bge-reranker-v2-m3**（轻量多语言默认项）与 **Qwen3 Reranker（0.6B/4B）**（质量最高档，实测 NDCG@10 0.671、recall@5 +27%，[横评](https://contracollective.com/blog/bge-reranker-v2-vs-cohere-rerank-3-vs-qwen3-reranker-m5-max-mlx-2026)）是两大主流。重要警示：**reranker 并非单调有益，社区多次报告劣化案例，必须 A/B 对拍无重排基线**。

---

## 3. 知识库产品形态演进

### 3.1 国际头部产品

- **Notion**：2025-09-18 发布 3.0，AI 重构为 Agents（[官方博客](https://www.notion.com/blog/introducing-notion-3-0)）；2026-02-24 的 3.3 上线 Custom Agents；**2026-10-19 大改版**：agent 拥有独立"电脑与浏览器"、单任务最长 24 小时、"Review for me"安全审阅模式、BYOK、MCP 重构为"外部 agent 可把 Notion 当共享上下文"、统一 AI 用量指挥中心（[releases](https://www.notion.com/releases/2026-10-19)）。
- **Atlassian**：Rovo（Search/Chat/Agents）随 Premium/Enterprise 提供；2026-09 Rovo Chat 支持会话内引入 agent 与自定义技能。
- **Glean**：2025-06 Series F 1.5 亿美元、估值 72 亿；2026-08 发布 Tau 桌面 AI workspace；Glean Agents 支持自主长任务与治理控制（[glean.com](https://www.glean.com/blog/glean-agents-go-2026)）。
- **参照系**：Anthropic Agent Skills（模块化能力包）+ Claude for Small Business 连接器；ChatGPT deep research + Company knowledge（自定义 MCP connector）；NotebookLM 2026-07 更名 Gemini Notebook（三面板、报告/幻灯等交付物、agentic 能力）。

### 3.2 开源/可私有化 RAG 平台（最直接竞品）

| 产品 | 2025-2026 关键动向 | 知识库能力边界 |
|------|--------------------|----------------|
| **Dify**（~14.5 万 star） | 2025-09 Knowledge Pipeline（可视化摄入）；2026-01 多模态检索 + **Agentic RAG**（单节点自主推理） | 导入→切片→检索→问答；**无协同编辑、无知识运营** |
| **RAGFlow** | 0.20（2025-08）multi-agent deep research 模板；2026-04 转型"agent 时代的数据底座/context engine"，agentic RAG 分思考档位；1.0 预览转 agent 循环架构 | 同上 |
| **FastGPT** | 2026-11 RAG 防幻觉指南（双引擎检索、集合标签）；插件与 Agent-loop 热更新 | 同上 |
| **MaxKB** | v10 LTS 术语库；2026-05 长期记忆 | 同上 |
| **AnythingLLM / Open WebUI** | 均支持知识库+agent+MCP；Open WebUI 自定义工具接 RAG 管线受限（[issue #23720](https://github.com/open-webui/open-webui)） | 同上 |

**关键确认**：上述产品**均无块级实时协同编辑，也无验证徽章/缺口发现/冲突裁决类知识运营能力**（产品文档与多方对比一致）。

### 3.3 中国市场

- **腾讯 ima**：2.0 于 2025-10 内测；2025-09 服务超 200 万企业用户、知识库文件超 2 亿；2026-05 上线 Skill 广场。姊妹产品**腾讯乐享已用 AI 自动发现重复/过期/责任不清的知识**——知识治理闭环的雏形，唯一公开案例。
- **飞书**："知识问答"2025-05 发布、V7.46（2025-10）全量，基于用户有权限的消息+文档+知识库作答。
- **阿里**：百炼知识库 2026-01 商业化收费；千问办公×百炼回答自动标注来源文档与章节。
- **WPS**：灵犀 + WPS 知识库作为 AI"外置记忆"；2026-07 WAIC 推 WPS 365"企业大脑"。
- **语雀**：2025-04 知识库 AI 问答；第三方评价其 AI 是"贴在传统笔记架构上的辅助增强"。
- **私有化交付市场**：2026 上半年约 10.86 亿元（+19%），其中私有化子市场 4.11 亿元（**+27.3%，快于 SaaS**）（自媒体口径）；源码交付是国企制造业刚需；主流路线 DeepSeek+RAG；竞品为 Dify/FastGPT/MaxKB/RAGFlow 私有化 + 云厂商知识库 + ERP 系厂商套件 + **PandaWiki**。

### 3.4 2026"新形态"共性

**普遍具备**：① Agent 化（助手问答→自主执行，24h 任务、审阅门控）；② Deep Research 成标配；③ **MCP 成为统一连接层**；④ 来源引用标注；⑤ "知识库+agent 平台"融合（RAGFlow 自称 context engine、Glean 上下文层）。

**普遍缺失（= 我们的差异化空间）**：① **知识运营闭环——验证徽章、缺口发现、冲突裁决在所有 AI 原生产品中均未见**；最接近的是传统 KM 产品 Guru 的"每条知识有 owner + review date"验证模式，但它无 AI 原生块文档；② 知识新鲜度治理刚起步（腾讯乐享是唯一公开案例）；③ **协同编辑×AI 原生结合仍是空白**：Notion 有块协同但无验证运营，开源 RAG 平台连协同编辑都没有。

### 3.5 值得对标的开源新项目

- **Karpathy "LLM Wiki"**（gist，2026-04-04，HN 296 分）：以"idea file"让 agent 把原始资料编译成持续演进的个人 wiki，引爆"RAG→LLM Wiki"架构讨论（[gist](https://gist.github.com/karpathy/442a6bf555914893e9891c11519de94f)）；衍生项目 ex-brain、LangChain "Wiki Memory"（[langchain.com/blog/wiki-memory](https://www.langchain.com/blog/wiki-memory)）。→ "结构化可维护知识架构"叙事正当时，与我们的"AI 知识管家/活知识库"概念直接呼应，可借力。
- **DeepWiki**（Devin）：仓库自动生成可对话 wiki，代码域特化。
- **PandaWiki**（长亭科技，AGPL-3.0）：AI 创作/问答/搜索的开源 wiki，Docker 一键部署，开源数周 4.4k star——新出现的直接竞品，需跟踪。

---

## 4. 综合结论：3.0 技术主线

### 4.1 必须采用（2026 标配）

1. **技术栈**：新产品直接以 **Spring Boot 4 + Spring AI 2.x** 起步（全新代码库无历史包袱，跳过 2.x 的 Boot 3.5 基线）；Agentic 编排用 Spring AI Advisor/工具调用循环实现，深度研究类长任务引入 **Temporal Java SDK** 做步骤级 checkpoint + human-in-the-loop；LangChain4j 仅作多模型接入补充。
2. **MCP 双向原生**（提前至 M1）：`@McpTool` 暴露检索/问答/块引用为 MCP Server（Streamable HTTP）+ 内部作 MCP Client 消费外部工具；**Java SDK 当前锚定 2025-11-25 spec，2026-07-28 无状态化修订列入 2027 演进项**。
3. **AG-UI 事件模式**：问答/Agent 过程的前端流式与状态同步按 AG-UI 事件模型设计（SSE/WebSocket），M0 即定事件 schema。
4. **混合检索 + 权限过滤内嵌两路检索分支**（向量与关键词都在检索层过滤，而不是生成前才过滤——安全要求，[Domino](https://domino.ai/blog/enterprise-rag-production)）。
5. **Contextual Retrieval** 入库管线（M0 内建）；**本地重排**（bge-reranker-v2-m3 默认，A/B 对拍进评测门禁）。
6. **解析管道换代**：Docling 为主（CLI/独立解析服务容器）+ MinerU VLM 双级路由处理扫描件；Tika 退役。
7. **评测闭环升级**：自建金标集 + RAGAS 指标 + 检索/生成分段评测 + CI 回归（M1 第一项）。
8. **Table stakes 跟进**：deep research 模式、custom agent 工作台（对齐 Agent Skills 打包范式）、答案引用标注到块级、模型路由/BYOK、AI 用量治理面板（对标 Notion AI Command Center）。

### 4.2 观望

- **轻量 GraphRAG**：保留实体-关系层用于多跳问题；不引入 Neo4j 重型社区摘要管线。
- **ColPali/视觉检索**：仅当扫描件占比高的客户场景试点。
- **Cross-session 记忆**：轻量自研（用户偏好摘要），不引入 Mem0/Zep 外置服务。
- **A2A**：落地尚浅，暂缓；出现跨厂商 Agent 联盟需求再评估。
- **AG-UI 之外的前端 Agent 框架**（CopilotKit 等）：AG-UI 协议本身已够，Vue 侧自实现事件消费。

### 4.3 放弃/拒绝

- ❌ 换 Python/TS 栈做 Agent（Spring AI 2.x 已覆盖，换栈丢掉交付护城河）
- ❌ 无界循环 agentic 检索（限 2-3 轮）
- ❌ 重型记忆层、云解析 API（数据出域）、单机私有化引入 Milvus/K8s 分布式栈
- ❌ 可视化 Agent 编排器（OpenAI 弃用可视化 Builder 已佐证代码优先路线）
- ❌ "纯长上下文替代检索"（仅在 <500 页稳定子库作为直塞模式保留）

### 4.4 遗留给技术架构设计的新决策点

- **D8 · 存储选型**：PostgreSQL + pgvector（万级-十万级文档够用、主权简单）vs MySQL + 内嵌 Lucene（沿 2.x 经验）vs Qdrant 单机（延迟/过滤最优、多一个进程）——技术架构设计时定案。
- **D9 · 解析服务形态**：Docling 以独立容器（sidecar/独立进程）还是进程内调用——影响部署包形态。

---

## 5. 对产品方案的修订（已同步至 [产品方案.md](./产品方案.md) v0.2）

1. §9 **D6 技术栈**由"倾向 A"升级为"调研后确认：Java 不换栈，Boot 4 + Spring AI 2.x 新基线起步"
2. §6 **M0**：解析管道改为 Docling + MinerU 双级路由；新增"AG-UI 事件 schema 定义"
3. §6 **MCP Server** 从 M3 提前到 M1（MCP 已是 2026 table stakes）
4. §5/§6 新增：Agent Skills 打包范式（M2 巡检/写作流程）、AI 用量治理面板
5. §7 竞品表按 2026 实况刷新（Notion 3.0 agents、开源 RAG 平台边界、PandaWiki、腾讯乐享、Guru）
6. §9 新增 **D8 存储选型**、**D9 解析服务形态**两个待决点
7. §1.2 继承表更新：LLM 中立层实现升级为 Spring AI 2.x、Tika 退役、权限过滤内嵌检索分支

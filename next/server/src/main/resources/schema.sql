-- Fast Knowledge 3.0 · M0 schema（H2 MODE=MySQL 与 MySQL 5.7+ 兼容）
-- 设计要点：
--  * fk_page.content_md 是文档 source of truth（markdown-first，C2 条件：产品语义状态落自有表）
--  * 块 id 持久化在 markdown 内（块级 attribute），chunk↔块引用锚点 M1 细化
--  * fk_qa_session 记录问答历史（产品语义状态，不依赖框架 AgentStateStore——那是恢复优化层）

CREATE TABLE IF NOT EXISTS fk_page (
    id          VARCHAR(64)  NOT NULL PRIMARY KEY,
    space_id    VARCHAR(64)  NOT NULL DEFAULT 'default',
    title       VARCHAR(255) NOT NULL,
    content_md  MEDIUMTEXT   NULL,
    -- M0.5 页面状态机:AI 起草(DRAFT)→ 人审核转正(PUBLISHED)/驳回(REJECTED);存量页默认 PUBLISHED
    status         VARCHAR(16)  NOT NULL DEFAULT 'PUBLISHED',
    version        INT          NOT NULL DEFAULT 1,
    ai_generated   TINYINT      NOT NULL DEFAULT 0,
    ai_draft_md    MEDIUMTEXT   NULL,           -- AI 原始产出快照(溯源 + 转正时 edited 比对)
    source_summary VARCHAR(512) NULL,           -- 起草来源(主题/素材摘要)
    -- M2-A 验证机制(差异化三件套之一;AI 自动质检为默认,人只做背书例外——Guru 转型教训)
    verified_by    VARCHAR(64)  NULL,           -- 最近一次人工背书的 actor
    verified_at    TIMESTAMP    NULL,
    verify_due_at  TIMESTAMP    NULL,           -- 背书有效期;过期进验证队列
    superseded_by  VARCHAR(64)  NULL,           -- M2-A 冲突裁决"取代"指向(bi-temporal:取代=失效而非删除)
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 既有库升级(H2 幂等;MySQL 迁移时另行脚本化——MySQL 不支持 ADD COLUMN IF NOT EXISTS)
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS status         VARCHAR(16)  NOT NULL DEFAULT 'PUBLISHED';
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS version        INT          NOT NULL DEFAULT 1;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS ai_generated   TINYINT      NOT NULL DEFAULT 0;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS ai_draft_md    MEDIUMTEXT   NULL;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS source_summary VARCHAR(512) NULL;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS verified_by    VARCHAR(64) NULL;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS verified_at    TIMESTAMP NULL;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS verify_due_at  TIMESTAMP NULL;
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS superseded_by  VARCHAR(64) NULL;

CREATE TABLE IF NOT EXISTS fk_qa_session (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id  VARCHAR(64)  NOT NULL,
    question    TEXT         NOT NULL,
    answer      MEDIUMTEXT   NULL,
    refs_json   MEDIUMTEXT   NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_page_space ON fk_page (space_id);
CREATE INDEX IF NOT EXISTS idx_page_status ON fk_page (space_id, status);
CREATE INDEX IF NOT EXISTS idx_qa_session ON fk_qa_session (session_id);

-- M0.5 起草任务(LLM 在事务外、DB 短事务,任务表观测成败——搬 2.x WikiCompileService 纪律)
CREATE TABLE IF NOT EXISTS fk_draft_task (
    id          VARCHAR(64)  NOT NULL PRIMARY KEY,
    page_id     VARCHAR(64)  NULL,
    topic       VARCHAR(512) NOT NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING',   -- PENDING/GENERATING/DONE/FAILED
    error       VARCHAR(512) NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP    NULL
);

-- M0.5 审核留痕(采纳率观测的数据源:AI 产出全溯源,验收原则 2)
CREATE TABLE IF NOT EXISTS fk_review_log (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    page_id    VARCHAR(64)  NOT NULL,
    action     VARCHAR(32)  NOT NULL,   -- PUBLISH_AS_IS/PUBLISH_EDITED/PUBLISH_MANUAL/REJECT
    actor      VARCHAR(64)  NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_review_page ON fk_review_log (page_id);

-- M1-A 检索日志与知识缺口(§4.2-1 反转默认态的感知层:无结果检索 = 缺口信号)
CREATE TABLE IF NOT EXISTS fk_search_log (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(64)  NULL,
    query      VARCHAR(512) NOT NULL,
    hit_count  INT          NOT NULL DEFAULT 0,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS fk_gap_query (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    query         VARCHAR(512) NOT NULL,
    occurrences   INT          NOT NULL DEFAULT 1,
    status        VARCHAR(16)  NOT NULL DEFAULT 'OPEN',   -- OPEN/DRAFTED/IGNORED
    draft_page_id VARCHAR(64)  NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gap_status ON fk_gap_query (status, occurrences);

-- M2-A 验证质检日志(Guru Quality Log 形态:置信度+理由;AI 默认质检,人背书例外)
CREATE TABLE IF NOT EXISTS fk_verify_log (
    id         BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    page_id    VARCHAR(64)   NOT NULL,
    verdict    VARCHAR(24)   NOT NULL,          -- OK / NEEDS_REVERIFY
    confidence DOUBLE        NOT NULL DEFAULT 0,
    reasons    VARCHAR(1000) NULL,
    auto_action VARCHAR(24)  NULL,              -- AUTO_UNVERIFY(高置信自动动作) / NULL(仅建议)
    created_at TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_verify_page ON fk_verify_log (page_id);

-- M2-B 冲突裁决(差异化三件套之三):新页转正时与既有已发布页相似度超阈 → 候选 → 人裁决
--   REPLACE = 新取代旧(旧页 SUPERSEDED,bi-temporal 失效而非删除)
--   COEXIST = 并存(两者皆有效,如适用范围不同)
--   DISMISS = 误报关闭
CREATE TABLE IF NOT EXISTS fk_conflict (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    new_page_id VARCHAR(64)  NOT NULL,
    old_page_id VARCHAR(64)  NOT NULL,
    similarity  DOUBLE       NOT NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'OPEN',   -- OPEN/REPLACED/COEXIST/DISMISSED
    decided_by  VARCHAR(64)  NULL,
    decided_at  TIMESTAMP    NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_conflict_status ON fk_conflict (status);

-- M1-F 运行时配置(LLM/Embedding/外连管控,管理界面配置即生效;DB 覆盖 env 默认)
CREATE TABLE IF NOT EXISTS fk_config (
    cfg_key    VARCHAR(64)  NOT NULL PRIMARY KEY,
    cfg_value  VARCHAR(1024) NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- M1-G 评测闭环(2.x WP3 吸收:golden set 门禁,检索/问答类功能合入前置)
CREATE TABLE IF NOT EXISTS fk_eval_dataset (
    id         VARCHAR(64)  NOT NULL PRIMARY KEY,
    name       VARCHAR(128) NOT NULL,
    space_id   VARCHAR(64)  NOT NULL DEFAULT 'default',
    top_k      INT          NOT NULL DEFAULT 5,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS fk_eval_case (
    id                VARCHAR(64)  NOT NULL PRIMARY KEY,
    dataset_id        VARCHAR(64)  NOT NULL,
    question          VARCHAR(512) NOT NULL,
    expected_page_ids VARCHAR(512) NULL,   -- 逗号分隔
    expected_keywords VARCHAR(512) NULL,   -- 逗号分隔
    enabled           TINYINT      NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS fk_eval_run (
    id          VARCHAR(64) NOT NULL PRIMARY KEY,
    dataset_id  VARCHAR(64) NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'RUNNING',   -- RUNNING/DONE/FAILED
    with_judge  TINYINT     NOT NULL DEFAULT 0,
    metrics_json MEDIUMTEXT NULL,
    started_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP   NULL
);

CREATE TABLE IF NOT EXISTS fk_eval_run_item (
    id            VARCHAR(64)  NOT NULL PRIMARY KEY,
    run_id        VARCHAR(64)  NOT NULL,
    case_id       VARCHAR(64)  NOT NULL,
    question      VARCHAR(512) NOT NULL,
    hit_page_ids  VARCHAR(512) NULL,
    first_hit_rank INT         NULL,
    recall        DOUBLE       NOT NULL DEFAULT 0,
    keyword_hit   TINYINT      NOT NULL DEFAULT 0,
    faithfulness  DOUBLE       NULL,
    latency_ms    INT          NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_eval_case_ds ON fk_eval_case (dataset_id);
CREATE INDEX IF NOT EXISTS idx_eval_item_run ON fk_eval_run_item (run_id);

-- M1-K 知识图谱+轻本体(本体评估路线 A:不新增图库/类型外置配置/起步≤30 类型)
-- 轻本体类型字典(版本化配置;实体/关系类型 + 术语别名)
CREATE TABLE IF NOT EXISTS fk_kg_type (
    name  VARCHAR(64) NOT NULL,
    kind  VARCHAR(16) NOT NULL,              -- ENTITY / RELATION
    aliases VARCHAR(255) NULL,
    PRIMARY KEY (name, kind)
);

-- 实体与关系(邻接表;bi-temporal:valid_until NULL=当前有效,取代=失效而非删除)
CREATE TABLE IF NOT EXISTS fk_kg_entity (
    id              VARCHAR(64)  NOT NULL PRIMARY KEY,
    space_id        VARCHAR(64)  NOT NULL DEFAULT 'default',
    name            VARCHAR(128) NOT NULL,
    type            VARCHAR(64)  NOT NULL,
    description     VARCHAR(512) NULL,
    source_block_id VARCHAR(64)  NULL
);

CREATE TABLE IF NOT EXISTS fk_kg_edge (
    id                VARCHAR(64) NOT NULL PRIMARY KEY,
    space_id          VARCHAR(64) NOT NULL DEFAULT 'default',
    src_entity_id     VARCHAR(64) NOT NULL,
    dst_entity_id     VARCHAR(64) NOT NULL,
    relation          VARCHAR(64) NOT NULL,
    weight            DOUBLE      NOT NULL DEFAULT 1,
    evidence_block_id VARCHAR(64) NULL,
    valid_from        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    valid_until       TIMESTAMP   NULL
);

-- grounding 待裁决队列(抽取实体名未匹配既有实体 → 人裁 合并/新建/忽略)
CREATE TABLE IF NOT EXISTS fk_kg_grounding (
    id              VARCHAR(64)  NOT NULL PRIMARY KEY,
    space_id        VARCHAR(64)  NOT NULL DEFAULT 'default',
    proposed_name   VARCHAR(128) NOT NULL,
    type            VARCHAR(64)  NOT NULL,
    source_block_id VARCHAR(64)  NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'OPEN',   -- OPEN/MERGED/NEW/IGNORED
    merged_to       VARCHAR(64)  NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_kg_entity_name ON fk_kg_entity (space_id, name);
CREATE INDEX IF NOT EXISTS idx_kg_edge_src ON fk_kg_edge (src_entity_id);
CREATE INDEX IF NOT EXISTS idx_kg_edge_dst ON fk_kg_edge (dst_entity_id);
CREATE INDEX IF NOT EXISTS idx_kg_grounding_status ON fk_kg_grounding (status);

-- M1-L LLM 用量可观测(2.x WP10 吸收):scene 级 trace + 月度配额护栏
CREATE TABLE IF NOT EXISTS fk_llm_trace (
    id             BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scene          VARCHAR(32)  NOT NULL,        -- qa/draft/verify/research/judge/rerank/agentic/embed
    model          VARCHAR(64)  NULL,
    latency_ms     INT          NOT NULL DEFAULT 0,
    tokens_in      INT          NOT NULL DEFAULT 0,   -- 估算:字符/2(CJK 近似,文档注明)
    tokens_out     INT          NOT NULL DEFAULT 0,
    cost_est       DOUBLE       NOT NULL DEFAULT 0,   -- 按配置单价估算(元)
    correlation_id VARCHAR(64)  NULL,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trace_scene_time ON fk_llm_trace (scene, created_at);

-- M2-G F2 上下文压缩:会话摘要轮转(产品语义状态自有表=C2;AgentStateStore 仅恢复优化层)
CREATE TABLE IF NOT EXISTS fk_session_summary (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(64)  NOT NULL,
    gen        INT          NOT NULL,          -- 轮转代数;框架 sessionId = base# g{gen}
    summary    VARCHAR(2000) NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_summary_session ON fk_session_summary (session_id, gen);

-- M3 连接器:OA/网盘挂载目录同步状态(相对路径为键,size+mtime 变更检测)
CREATE TABLE IF NOT EXISTS fk_connector_sync (
    rel_path   VARCHAR(512) NOT NULL PRIMARY KEY,
    size_bytes BIGINT       NOT NULL,
    mtime      BIGINT       NOT NULL,
    page_id    VARCHAR(64)  NULL,
    status     VARCHAR(16)  NOT NULL DEFAULT 'SYNCED',   -- SYNCED/FAILED
    error      VARCHAR(512) NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- M2-C 贡献激励与站内通知
ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS created_by VARCHAR(64) NULL;

CREATE TABLE IF NOT EXISTS fk_notification (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind       VARCHAR(32)  NOT NULL,       -- DRAFT_READY/CONFLICT/UNVERIFIED/GAP_DRAFTED/VERIFIED
    payload    VARCHAR(512) NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 每用户已读游标(未读 = id > cursor)
CREATE TABLE IF NOT EXISTS fk_notif_read (
    user_id      BIGINT NOT NULL PRIMARY KEY,
    last_read_id BIGINT NOT NULL DEFAULT 0
);

-- M2-D 段落级编辑锁(协同增强先行件:段落锁+发布合并;实时协同 CRDT 留探索)
CREATE TABLE IF NOT EXISTS fk_page_lock (
    page_id    VARCHAR(64) NOT NULL,
    lock_key   VARCHAR(32) NOT NULL,     -- 块序号(顶层 block ord)或 'page'
    user_id    BIGINT      NOT NULL,
    username   VARCHAR(64) NOT NULL,
    expires_at TIMESTAMP   NOT NULL,
    PRIMARY KEY (page_id, lock_key)
);

-- M2-E Agent 工作台:自定义 agent(流程知识以 Skills 可移植格式打包;MCP=传输层)
CREATE TABLE IF NOT EXISTS fk_agent (
    id         VARCHAR(64)  NOT NULL PRIMARY KEY,
    name       VARCHAR(64)  NOT NULL UNIQUE,
    kind       VARCHAR(16)  NOT NULL,          -- QA/INSPECT/WRITING/CUSTOM
    sys_prompt MEDIUMTEXT   NOT NULL,
    tools      VARCHAR(255) NOT NULL DEFAULT 'kb_search',  -- 逗号分隔工具名
    space_id   VARCHAR(64)  NULL,             -- NULL=全空间
    enabled    TINYINT      NOT NULL DEFAULT 1,
    created_by VARCHAR(64)  NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- M3-A 服务账号 API Key(2.x 基因:系统集成鉴权;hash 存储,明文仅创建时返回一次)
CREATE TABLE IF NOT EXISTS fk_api_key (
    id         VARCHAR(64)  NOT NULL PRIMARY KEY,
    name       VARCHAR(128) NOT NULL,
    key_hash   VARCHAR(128) NOT NULL UNIQUE,
    scope      VARCHAR(16)  NOT NULL DEFAULT 'READ',   -- READ/WRITE
    status     VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_by VARCHAR(64)  NULL,
    last_used_at TIMESTAMP  NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 起步类型字典(≤30,红线三)
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('设备', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('部门', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('制度', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('流程', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('岗位', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('指标', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('场所', 'ENTITY');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('规定了', 'RELATION');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('适用于', 'RELATION');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('要求', 'RELATION');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('负责', 'RELATION');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('取代', 'RELATION');
MERGE INTO fk_kg_type (name, kind) KEY(name, kind) VALUES ('属于', 'RELATION');

-- M1-D 块索引(检索单元=块;在线块与文件解析块同池原则的 3.0 起步形态)
-- embed_vec:逗号分隔 float32;embedding 未配置时为 NULL(降级纯关键词)
CREATE TABLE IF NOT EXISTS fk_block (
    id         VARCHAR(64)  NOT NULL PRIMARY KEY,
    page_id    VARCHAR(64)  NOT NULL,
    ord        INT          NOT NULL,
    kind       VARCHAR(16)  NOT NULL,          -- heading/para/table/list/code
    content_md MEDIUMTEXT   NOT NULL,
    embed_vec  TEXT         NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_block_page ON fk_block (page_id);
ALTER TABLE fk_block ADD COLUMN IF NOT EXISTS space_id VARCHAR(64) NULL;

-- M1-E 空间与成员权限(M0 表缺口,沿 2.x KB ACL 模型:READ/WRITE/ADMIN)
CREATE TABLE IF NOT EXISTS fk_space (
    id          VARCHAR(64)  NOT NULL PRIMARY KEY,
    name        VARCHAR(128) NOT NULL,
    description VARCHAR(512) NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS fk_space_member (
    space_id VARCHAR(64) NOT NULL,
    user_id  BIGINT      NOT NULL,
    role     VARCHAR(16) NOT NULL,             -- READ/WRITE/ADMIN
    created_at TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (space_id, user_id)
);

-- 存量迁移:默认空间 + 既有系统管理员授空间 ADMIN(幂等)
MERGE INTO fk_space (id, name) KEY(id) VALUES ('default', '默认空间');
INSERT INTO fk_space_member (space_id, user_id, role)
SELECT 'default', id, 'ADMIN' FROM fk_user WHERE role = 'ADMIN'
  AND NOT EXISTS (SELECT 1 FROM fk_space_member m WHERE m.space_id = 'default' AND m.user_id = fk_user.id);

-- M1-B 导入文档资产(自动采集路径第一来源:导入 → 解析 → AI 起草 → 人审核)
-- parsed_text 留存解析产物(溯源 + 可重跑,2.x 解析产物存 OSS 的单机等价物)
CREATE TABLE IF NOT EXISTS fk_file (
    id              VARCHAR(64)  NOT NULL PRIMARY KEY,
    space_id        VARCHAR(64)  NOT NULL DEFAULT 'default',
    name            VARCHAR(255) NOT NULL,
    mime            VARCHAR(128) NULL,
    size_bytes      BIGINT       NOT NULL DEFAULT 0,
    parsed_text     MEDIUMTEXT   NULL,
    parse_status    VARCHAR(16)  NOT NULL DEFAULT 'PENDING',   -- PENDING/PARSED/FAILED
    parse_error     VARCHAR(512) NULL,
    draft_page_id   VARCHAR(64)  NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE fk_page ADD COLUMN IF NOT EXISTS source_file_id VARCHAR(64) NULL;

CREATE TABLE IF NOT EXISTS fk_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name  VARCHAR(64)  NULL,
    role          VARCHAR(16)  NOT NULL DEFAULT 'USER',
    status        VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

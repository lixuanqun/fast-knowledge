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
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS fk_qa_session (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id  VARCHAR(64)  NOT NULL,
    question    TEXT         NOT NULL,
    answer      MEDIUMTEXT   NULL,
    refs_json   MEDIUMTEXT   NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_page_space ON fk_page (space_id);
CREATE INDEX IF NOT EXISTS idx_qa_session ON fk_qa_session (session_id);

CREATE TABLE IF NOT EXISTS fk_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name  VARCHAR(64)  NULL,
    role          VARCHAR(16)  NOT NULL DEFAULT 'USER',
    status        VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

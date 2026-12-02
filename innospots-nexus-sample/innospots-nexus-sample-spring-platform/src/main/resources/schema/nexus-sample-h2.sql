-- 示例公告领域（H2 / MODE=PostgreSQL）
-- 与 innospots-nexus-sample-platform 的 AnnouncementEntity 对齐。
-- 由 application-local.yaml / application-test.yaml 的
-- spring.sql.init.schema-locations 追加加载。
--
-- created_at / updated_at / created_by / updated_by 来自 BaseEntity 的自动填充字段，
-- 缺列会导致 MyBatis-Plus 生成的 SELECT 报 42122（column not found）。

CREATE TABLE IF NOT EXISTS nx_sample_announcement (
    announcement_id VARCHAR(32)   NOT NULL,
    title           VARCHAR(128)  NOT NULL,
    body            VARCHAR(4000) NOT NULL,
    status          VARCHAR(16)   NOT NULL,
    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    created_by      VARCHAR(64),
    updated_by      VARCHAR(64),
    CONSTRAINT pk_nx_sample_announcement PRIMARY KEY (announcement_id)
);

CREATE INDEX IF NOT EXISTS idx_nx_sample_announcement_status
    ON nx_sample_announcement (status);

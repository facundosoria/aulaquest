ALTER TABLE course_external_group
    ADD COLUMN telegram_thread_id BIGINT,
    ADD COLUMN discord_thread_id VARCHAR(64),
    ADD COLUMN discord_thread_name VARCHAR(120),
    ADD COLUMN status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN closed_at TIMESTAMPTZ,
    ADD COLUMN closed_by UUID;

CREATE TABLE user_external_account (
    user_id UUID PRIMARY KEY,
    telegram_chat_id VARCHAR(32) UNIQUE,
    discord_webhook_url VARCHAR(1024),
    telegram_categories VARCHAR(256),
    discord_categories VARCHAR(256),
    linked_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE user_external_bind_code (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    code_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ
);

CREATE INDEX idx_user_external_bind_code_hash ON user_external_bind_code (code_hash);

CREATE TABLE course_alert_rule (
    id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    rule_type VARCHAR(64) NOT NULL,
    threshold_days INT NOT NULL DEFAULT 7,
    threshold_percent INT NOT NULL DEFAULT 10,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    notify_channels VARCHAR(128) NOT NULL DEFAULT 'IN_APP,TELEGRAM',
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by UUID NOT NULL,
    UNIQUE (course_id, rule_type)
);

ALTER TABLE user_notifications
    ADD COLUMN action_type VARCHAR(64),
    ADD COLUMN action_label VARCHAR(120),
    ADD COLUMN action_payload TEXT,
    ADD COLUMN action_executed_at TIMESTAMPTZ;

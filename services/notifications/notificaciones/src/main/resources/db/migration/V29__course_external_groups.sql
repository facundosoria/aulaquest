CREATE TABLE course_external_group (
    course_id UUID PRIMARY KEY,
    telegram_chat_id VARCHAR(32),
    telegram_invite_url VARCHAR(1024),
    discord_webhook_url VARCHAR(1024),
    discord_invite_url VARCHAR(1024),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by UUID NOT NULL
);

CREATE TABLE course_external_bind_code (
    id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    professor_user_id UUID NOT NULL,
    code_hash CHAR(64) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_course_external_bind_code_hash ON course_external_bind_code (code_hash);

CREATE TABLE course_external_broadcast (
    event_id UUID NOT NULL,
    consumer VARCHAR(64) NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (event_id, consumer)
);

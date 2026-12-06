ALTER TABLE course_external_group
    ADD COLUMN discord_guild_id VARCHAR(64),
    ADD COLUMN discord_channel_id VARCHAR(64);

CREATE TABLE course_discord_bot_invite (
    id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    professor_user_id UUID NOT NULL,
    state_hash CHAR(64) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_course_discord_bot_invite_hash ON course_discord_bot_invite (state_hash);

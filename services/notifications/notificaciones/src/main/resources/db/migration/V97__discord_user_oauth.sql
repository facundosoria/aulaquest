ALTER TABLE user_external_account
    ADD COLUMN discord_user_id VARCHAR(64),
    ADD COLUMN discord_dm_channel_id VARCHAR(64);

CREATE UNIQUE INDEX ux_user_external_account_discord_user_id
    ON user_external_account (discord_user_id);

CREATE TABLE user_discord_oauth (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    state_hash CHAR(64) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_user_discord_oauth_hash ON user_discord_oauth (state_hash);

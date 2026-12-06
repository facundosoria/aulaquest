-- V104: Track when Discord refused a 1:1 DM (HTTP 403 Forbidden due to no mutual server)
ALTER TABLE user_external_account
    ADD COLUMN IF NOT EXISTS discord_dm_refused_at TIMESTAMPTZ NULL;

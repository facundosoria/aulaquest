-- Rollback: U103__align_discord_hash_columns_and_archive_effect.sql
-- Description: Restores the CHAR(64) type of V103 and the old archive_effect CHECK, which still admits
-- PURGE_SOCIAL. The rows V103 moved to UNTOUCHED are not restored: the purge no longer exists, so the old value
-- would not be read anyway.

ALTER TABLE user_discord_oauth ALTER COLUMN state_hash TYPE CHAR(64);
ALTER TABLE course_discord_bot_invite ALTER COLUMN state_hash TYPE CHAR(64);

ALTER TABLE chat_channel DROP CONSTRAINT ck_chat_channel_archive_effect;
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_archive_effect
    CHECK (archive_effect IN ('PURGE_SOCIAL', 'RETAIN_UNDER_REGIME', 'UNTOUCHED'));

DROP INDEX IF EXISTS idx_course_discord_bot_invite_hash;
DROP TABLE IF EXISTS course_discord_bot_invite;
ALTER TABLE course_external_group
    DROP COLUMN IF EXISTS discord_channel_id,
    DROP COLUMN IF EXISTS discord_guild_id;

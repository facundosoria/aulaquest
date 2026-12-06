-- U104: Drop discord_dm_refused_at column
ALTER TABLE user_external_account
    DROP COLUMN IF EXISTS discord_dm_refused_at;

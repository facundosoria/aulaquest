-- Rollback: U52__drop_warning_sent_from_chat_channel_retention.sql
-- Description: Reverts V52__add_warning_sent_to_chat_channel_retention.sql (HU 5/2 - T05).

DROP INDEX IF EXISTS idx_chat_channel_retention_warning;

ALTER TABLE chat_channel_retention
    DROP COLUMN IF EXISTS warning_sent_at,
    DROP COLUMN IF EXISTS warning_sent;

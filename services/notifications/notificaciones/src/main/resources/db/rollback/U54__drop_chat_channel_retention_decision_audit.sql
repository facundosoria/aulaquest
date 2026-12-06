-- Rollback: U54__drop_chat_channel_retention_decision_audit.sql
-- Description: Drops retention decision audit table and decision columns from chat_channel_retention.

DROP TABLE IF EXISTS chat_channel_retention_decision_audit;

ALTER TABLE chat_channel_retention
    DROP COLUMN IF EXISTS decision_at,
    DROP COLUMN IF EXISTS decision_by;

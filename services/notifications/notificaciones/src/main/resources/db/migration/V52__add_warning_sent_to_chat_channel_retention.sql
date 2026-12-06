-- Migration: V52__add_warning_sent_to_chat_channel_retention.sql
-- Description: Adds warning sent tracking flag and composite index for retention expiration control (HU 5/2 - T05).

ALTER TABLE chat_channel_retention
    ADD COLUMN warning_sent BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN warning_sent_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_chat_channel_retention_warning
    ON chat_channel_retention (retention_status, warning_sent, retention_expires_at);

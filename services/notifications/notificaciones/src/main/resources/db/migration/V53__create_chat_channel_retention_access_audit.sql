-- Migration: V53__create_chat_channel_retention_access_audit.sql
-- Description: Creates audit table to trace access to retained chat channel histories (HU 5/2 - T06, BR-03).

CREATE TABLE IF NOT EXISTS chat_channel_retention_access_audit (
    id UUID PRIMARY KEY,
    channel_id UUID NOT NULL,
    user_id UUID NOT NULL,
    user_roles VARCHAR(255),
    accessed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_retention_audit_channel FOREIGN KEY (channel_id)
        REFERENCES chat_channel(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_retention_audit_channel_time
    ON chat_channel_retention_access_audit (channel_id, accessed_at DESC);

CREATE INDEX IF NOT EXISTS idx_retention_audit_user
    ON chat_channel_retention_access_audit (user_id);

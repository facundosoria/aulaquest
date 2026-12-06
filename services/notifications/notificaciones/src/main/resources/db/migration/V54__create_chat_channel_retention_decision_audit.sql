-- Migration: V54__create_chat_channel_retention_decision_audit.sql
-- Description: Creates immutable audit table and outbox columns for administrative retention decisions (HU 5/2 - T07).

ALTER TABLE chat_channel_retention
    ADD COLUMN decision_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN decision_by UUID;

CREATE TABLE chat_channel_retention_decision_audit (
    id UUID PRIMARY KEY,
    decision_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    course_id UUID NOT NULL,
    action VARCHAR(50) NOT NULL,
    responsible_user_id UUID NOT NULL,
    decided_at TIMESTAMP WITH TIME ZONE NOT NULL,
    affected_resource VARCHAR(255) NOT NULL,
    reason VARCHAR(1000),
    retention_status_before VARCHAR(50) NOT NULL,
    retention_status_after VARCHAR(50) NOT NULL,
    new_retention_expires_at TIMESTAMP WITH TIME ZONE,
    new_retention_period VARCHAR(50),
    CONSTRAINT fk_retention_decision_audit_channel FOREIGN KEY (channel_id)
        REFERENCES chat_channel (id) ON DELETE RESTRICT
);

CREATE INDEX idx_retention_decision_audit_channel
    ON chat_channel_retention_decision_audit (channel_id, decided_at DESC);

CREATE INDEX idx_retention_decision_audit_decision
    ON chat_channel_retention_decision_audit (decision_id);

CREATE INDEX idx_retention_decision_audit_user
    ON chat_channel_retention_decision_audit (responsible_user_id);

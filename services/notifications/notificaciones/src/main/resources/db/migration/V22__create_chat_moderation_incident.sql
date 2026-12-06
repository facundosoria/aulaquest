-- Migration: V3__create_chat_moderation_incident.sql
-- Description: Moderation incident over a message, and its protection against physical purge
-- (HU 4/5, T03).
--
-- This was V2 while Flyway was disabled in this module, so it had never been applied anywhere.
--
-- Changes made while renumbering:
--   - dropped CREATE ... IF NOT EXISTS, for the same reason as in V2;
--   - added the foreign key on message_id, now that chat_message exists;
--   - added the CHECK for status, whose values are the closed IncidentStatus enum;
--   - removed "ALTER TABLE chat_messages ADD COLUMN retention_hold": that column is now
--     chat_message.retained, created in V1. The ALTER was also what made it impossible to turn
--     Flyway on at all — it targeted a table that no migration created, because Hibernate's
--     ddl-auto was generating the schema instead.
--
-- Severity used to be a free String holding Spanish values ('BAJA', 'MEDIA', 'ALTA'), while the
-- moderation contract with G03 and the HU 4/3 tasks speak of LOW, MEDIUM and HIGH. It is now the
-- ModerationSeverity enum, with the contract's values and a CHECK, so a verdict arriving from G03
-- is stored as it was received instead of being translated at every boundary.
--
-- NOT NULL DEFAULT is back, as the original migration had it: an incident with no severity yet is
-- medium, which is the behaviour whoever wrote this chose. It was lost when the chain was
-- renumbered.

CREATE TABLE chat_moderation_incident (
    incident_id UUID PRIMARY KEY,
    message_id UUID NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    severity VARCHAR(50) NOT NULL DEFAULT 'MEDIUM',
    category VARCHAR(100),
    retention_hold BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_chat_moderation_incident_message
        FOREIGN KEY (message_id) REFERENCES chat_message (id),
    CONSTRAINT ck_chat_moderation_incident_severity
        CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_chat_moderation_incident_status
        CHECK (status IN ('PENDING', 'IN_APPEAL', 'CONFIRMED', 'DISMISSED')),
    CONSTRAINT ck_chat_moderation_incident_updated_at
        CHECK (updated_at IS NULL OR updated_at >= created_at)
);

CREATE INDEX idx_chat_moderation_incident_message_id
    ON chat_moderation_incident (message_id);

CREATE INDEX idx_chat_moderation_incident_status
    ON chat_moderation_incident (status);

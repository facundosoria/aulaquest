-- Rollback: U64__drop_resolution_notes_from_chat_incident.sql
-- Description: Drops resolution_notes column from chat_incident.

ALTER TABLE chat_incident
    DROP COLUMN IF EXISTS resolution_notes;

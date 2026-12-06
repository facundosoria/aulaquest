-- Rollback: U58__drop_severity_from_chat_incident.sql
-- Description: Drops severity column from chat_incident (HU 5/3 - T02).

ALTER TABLE chat_incident
    DROP CONSTRAINT IF EXISTS ck_chat_incident_severity;

ALTER TABLE chat_incident
    DROP COLUMN IF EXISTS severity;

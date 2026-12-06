-- Migration: V58__add_severity_to_chat_incident.sql
-- Description: Adds severity column to chat_incident (HU 5/3 - T02, RF-CHT-14).

ALTER TABLE chat_incident
    ADD COLUMN IF NOT EXISTS severity VARCHAR(20);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_chat_incident_severity'
    ) THEN
        ALTER TABLE chat_incident
            ADD CONSTRAINT ck_chat_incident_severity
            CHECK (severity IS NULL OR severity IN ('LOW', 'MEDIUM', 'HIGH'));
    END IF;
END $$;

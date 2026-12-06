-- Migration: V59__add_report_fields_to_chat_incident.sql
-- Description: Adds report_reason, report_comment and duplicate open report protection to chat_incident (HU 5/3 - T03, RF-CHT-14).

ALTER TABLE chat_incident
    ADD COLUMN IF NOT EXISTS report_reason VARCHAR(50),
    ADD COLUMN IF NOT EXISTS report_comment VARCHAR(500);

CREATE UNIQUE INDEX IF NOT EXISTS uq_chat_incident_open_user_report
    ON chat_incident (origin_message_id, reporter_id)
    WHERE reason = 'USER_REPORT' AND status = 'ABIERTO';

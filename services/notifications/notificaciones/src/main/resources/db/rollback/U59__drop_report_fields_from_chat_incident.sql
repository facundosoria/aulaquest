-- Rollback: U59__drop_report_fields_from_chat_incident.sql
-- Description: Drops report_reason, report_comment and duplicate open report protection from chat_incident (HU 5/3 - T03).

DROP INDEX IF EXISTS uq_chat_incident_open_user_report;

ALTER TABLE chat_incident
    DROP COLUMN IF EXISTS report_reason,
    DROP COLUMN IF EXISTS report_comment;

-- Rollback: U65__drop_chat_incident_access_audit.sql
-- Description: Drops chat_incident_access_audit table and its indexes.

DROP INDEX IF EXISTS idx_incident_access_audit_user;
DROP INDEX IF EXISTS idx_incident_access_audit_incident_time;
DROP TABLE IF EXISTS chat_incident_access_audit;

-- Rollback: U119__drop_chat_and_governance_organization_scope.sql
-- Description: Removes the organization scope V119 added to the chat module and the AI-governance alerts, with the incident trigger. Run after U120.

DROP INDEX IF EXISTS idx_ia_governance_alerts_org_created;
DROP INDEX IF EXISTS idx_chat_moderation_incident_org_course;
DROP INDEX IF EXISTS idx_chat_channel_org_course;
DROP TRIGGER IF EXISTS trg_chat_moderation_incident_scope ON chat_moderation_incident;
DROP FUNCTION IF EXISTS chat_moderation_incident_scope();
ALTER TABLE chat_moderation_incident DROP COLUMN IF EXISTS course_id;
ALTER TABLE chat_moderation_incident DROP COLUMN IF EXISTS organization_id;
ALTER TABLE course_ia_calibration DROP COLUMN IF EXISTS organization_id;
ALTER TABLE ia_governance_alerts DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_channel DROP COLUMN IF EXISTS organization_id;
ALTER TABLE course_projection DROP COLUMN IF EXISTS organization_id;
ALTER TABLE student_profile_status DROP COLUMN IF EXISTS organization_id;
ALTER TABLE mail_log DROP COLUMN IF EXISTS organization_id;

-- Rollback: U121__drop_course_owned_notification_scope.sql
-- Description: Removes the triggers, functions, indexes and organization_id columns V121 added to course-owned data.
-- course_alert_rule is not touched: V88 drops it before V121 runs.

DROP INDEX IF EXISTS idx_chat_retention_batch_org_state_until;
DROP INDEX IF EXISTS idx_chat_channel_retention_org_course;
DROP INDEX IF EXISTS idx_chat_incident_org_course;
DROP INDEX IF EXISTS idx_course_external_group_org_course;
DROP INDEX IF EXISTS idx_wellbeing_signals_org_course;
DROP INDEX IF EXISTS idx_wellbeing_current_org_course;
DROP TRIGGER IF EXISTS trg_chat_channel_retention_organization ON chat_channel_retention;
DROP TRIGGER IF EXISTS trg_chat_retention_decision_audit_organization ON chat_channel_retention_decision_audit;
DROP TRIGGER IF EXISTS trg_chat_retention_processed_event_organization ON chat_course_retention_processed_event;
DROP TRIGGER IF EXISTS trg_chat_retention_batch_organization ON chat_retention_batch;
DROP TRIGGER IF EXISTS trg_chat_incident_organization ON chat_incident;
DROP TRIGGER IF EXISTS trg_course_external_group_organization ON course_external_group;
DROP TRIGGER IF EXISTS trg_course_external_bind_code_organization ON course_external_bind_code;
DROP TRIGGER IF EXISTS trg_wellbeing_signals_organization ON wellbeing_signals;
DROP TRIGGER IF EXISTS trg_wellbeing_ai_scores_organization ON wellbeing_ai_scores;
DROP TRIGGER IF EXISTS trg_wellbeing_weekly_activity_organization ON wellbeing_weekly_activity;
DROP TRIGGER IF EXISTS trg_wellbeing_current_organization ON wellbeing_current;
DROP TRIGGER IF EXISTS trg_wellbeing_state_changes_organization ON wellbeing_state_changes;
DROP TRIGGER IF EXISTS trg_wellbeing_messages_sent_organization ON wellbeing_messages_sent;
DROP TRIGGER IF EXISTS trg_wellbeing_recalculations_organization ON wellbeing_recalculations;
DROP TRIGGER IF EXISTS trg_chat_channel_retention_access_audit_organization ON chat_channel_retention_access_audit;
DROP TRIGGER IF EXISTS trg_chat_incident_access_audit_organization ON chat_incident_access_audit;
DROP TRIGGER IF EXISTS trg_chat_message_mention_organization ON chat_message_mention;
DROP FUNCTION IF EXISTS set_course_owned_organization();
DROP FUNCTION IF EXISTS set_channel_owned_organization();
DROP FUNCTION IF EXISTS set_incident_owned_organization();
DROP FUNCTION IF EXISTS set_mention_owned_organization();
ALTER TABLE chat_channel_retention DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_channel_retention_access_audit DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_channel_retention_decision_audit DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_course_retention_processed_event DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_retention_batch DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_incident DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_incident_access_audit DROP COLUMN IF EXISTS organization_id;
ALTER TABLE chat_message_mention DROP COLUMN IF EXISTS organization_id;
ALTER TABLE course_external_group DROP COLUMN IF EXISTS organization_id;
ALTER TABLE course_external_bind_code DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_signals DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_ai_scores DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_weekly_activity DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_current DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_state_changes DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_messages_sent DROP COLUMN IF EXISTS organization_id;
ALTER TABLE wellbeing_recalculations DROP COLUMN IF EXISTS organization_id;

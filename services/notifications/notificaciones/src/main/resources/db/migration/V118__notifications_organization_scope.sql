-- V118-V121 add organization_id as NOT NULL with no default and no backfill: the platform starts from
-- empty volumes and nothing may guess an organization for an existing row. On a database that already
-- holds rows in any table they scope, stop here with a message that says so, before any of them runs,
-- instead of failing halfway through with a bare "contains null values" from one of the ALTERs.
DO $$
DECLARE
    scoped TEXT;
    has_rows BOOLEAN;
BEGIN
    FOREACH scoped IN ARRAY ARRAY[
        'notifications', 'user_notifications', 'course_projection', 'chat_channel',
        'student_profile_status', 'chat_moderation_incident', 'course_ia_calibration',
        'ia_governance_alerts', 'chat_channel_retention', 'chat_channel_retention_access_audit',
        'chat_channel_retention_decision_audit', 'chat_course_retention_processed_event',
        'chat_retention_batch', 'chat_incident', 'chat_incident_access_audit',
        'chat_message_mention', 'course_external_group', 'course_external_bind_code',
        'wellbeing_signals', 'wellbeing_ai_scores', 'wellbeing_weekly_activity',
        'wellbeing_current', 'wellbeing_state_changes', 'wellbeing_messages_sent',
        'wellbeing_recalculations']
    LOOP
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I)', scoped) INTO has_rows;
        IF has_rows THEN
            RAISE EXCEPTION 'V118-V121 need an empty database: table % already has rows, and organization_id is required with nothing to fill it in', scoped
                USING ERRCODE = 'object_not_in_prerequisite_state',
                      HINT = 'Recreate the database volume, or migrate its data with an explicit organization first.';
        END IF;
    END LOOP;
END $$;

ALTER TABLE notifications
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE user_notifications
    ADD COLUMN organization_id UUID NOT NULL;

CREATE INDEX idx_notifications_org_recipient_unread
    ON notifications (organization_id, recipient_id, read, created_at DESC);

CREATE INDEX idx_user_notifications_org_user_unread
    ON user_notifications (organization_id, user_id, is_read, created_at DESC);

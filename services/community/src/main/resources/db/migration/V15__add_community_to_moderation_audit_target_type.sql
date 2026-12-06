-- Allow COMMUNITY target type in moderation audit logs for admin community actions.
ALTER TABLE moderation_audit_logs DROP CONSTRAINT ck_moderation_logs_target_type;
ALTER TABLE moderation_audit_logs
    ADD CONSTRAINT ck_moderation_logs_target_type
        CHECK (target_type IN ('POST', 'ANSWER', 'COMMENT', 'AGENT_NOTE', 'COMMUNITY'));

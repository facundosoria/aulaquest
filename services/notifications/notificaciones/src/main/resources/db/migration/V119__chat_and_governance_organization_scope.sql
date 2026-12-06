-- Organization scope for the chat module and the AI-governance alerts (A4 N-1, N-2, N-3).
--
-- The column is NOT NULL and has no default: every writer must say which organization a row belongs
-- to, so one that forgets fails instead of writing into another tenant.

ALTER TABLE course_projection
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE chat_channel
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE student_profile_status
    ADD COLUMN organization_id UUID NOT NULL;

-- A mail request from a platform account carries no organization, so this column is nullable. It has
-- no default: the delivery result is published with whatever organization the request named.
ALTER TABLE mail_log
    ADD COLUMN organization_id UUID;

ALTER TABLE chat_moderation_incident
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_moderation_incident ADD COLUMN course_id UUID;

ALTER TABLE course_ia_calibration
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE ia_governance_alerts
    ADD COLUMN organization_id UUID NOT NULL;

CREATE INDEX idx_chat_channel_org_course ON chat_channel (organization_id, course_id);
CREATE INDEX idx_chat_moderation_incident_org_course
    ON chat_moderation_incident (organization_id, course_id, created_at DESC);
CREATE INDEX idx_ia_governance_alerts_org_created
    ON ia_governance_alerts (organization_id, created_at DESC);

-- An incident never chooses its own organization: the database derives it from the row it is about
-- (the channel of the message). Every writer, current or future, therefore stores the tenant of the
-- data and cannot file an incident under another one. Alerts take the organization of the calibrated
-- course explicitly, from the application.
CREATE FUNCTION chat_moderation_incident_scope() RETURNS trigger AS $$
BEGIN
    SELECT c.organization_id, c.course_id
      INTO NEW.organization_id, NEW.course_id
      FROM chat_message m
      JOIN chat_channel c ON c.id = m.channel_id
     WHERE m.id = NEW.message_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'chat_moderation_incident: message % does not exist, so its organization is unknown',
            NEW.message_id USING ERRCODE = 'foreign_key_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_chat_moderation_incident_scope
    BEFORE INSERT ON chat_moderation_incident
    FOR EACH ROW EXECUTE FUNCTION chat_moderation_incident_scope();

-- Add organization ownership to Notifications data introduced after the original organization rollout.
-- The column is NOT NULL and has no default. New records inherit their organization from the row they
-- hang from, so callers cannot choose it in a request body.
--
-- course_alert_rule is not scoped here: V88 drops that table, and this migration runs after it.

ALTER TABLE chat_channel_retention
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_channel_retention_access_audit
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_channel_retention_decision_audit
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_course_retention_processed_event
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_retention_batch
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_incident
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_incident_access_audit
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chat_message_mention
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE course_external_group
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE course_external_bind_code
    ADD COLUMN organization_id UUID NOT NULL;

ALTER TABLE wellbeing_signals
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE wellbeing_ai_scores
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE wellbeing_weekly_activity
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE wellbeing_current
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE wellbeing_state_changes
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE wellbeing_messages_sent
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE wellbeing_recalculations
    ADD COLUMN organization_id UUID NOT NULL;

-- The owner of a row is the organization of the row it hangs from. When that row is not known yet (a
-- course whose projection has not arrived), the organization the application wrote is kept; a row that
-- names none is rejected by the NOT NULL constraint. On UPDATE, NEW.organization_id already carries
-- the old value.
CREATE FUNCTION set_course_owned_organization() RETURNS trigger AS $$
DECLARE
    parent_organization UUID;
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.course_id IS NOT DISTINCT FROM NEW.course_id THEN
        RETURN NEW;
    END IF;
    SELECT organization_id INTO parent_organization
      FROM course_projection WHERE course_id = NEW.course_id;
    NEW.organization_id := COALESCE(parent_organization, NEW.organization_id);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION set_channel_owned_organization() RETURNS trigger AS $$
DECLARE
    parent_organization UUID;
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.channel_id IS NOT DISTINCT FROM NEW.channel_id THEN
        RETURN NEW;
    END IF;
    SELECT organization_id INTO parent_organization
      FROM chat_channel WHERE id = NEW.channel_id;
    NEW.organization_id := COALESCE(parent_organization, NEW.organization_id);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION set_incident_owned_organization() RETURNS trigger AS $$
DECLARE
    parent_organization UUID;
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.incident_id IS NOT DISTINCT FROM NEW.incident_id THEN
        RETURN NEW;
    END IF;
    SELECT organization_id INTO parent_organization
      FROM chat_incident WHERE id = NEW.incident_id;
    NEW.organization_id := COALESCE(parent_organization, NEW.organization_id);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION set_mention_owned_organization() RETURNS trigger AS $$
DECLARE
    parent_organization UUID;
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.message_id IS NOT DISTINCT FROM NEW.message_id THEN
        RETURN NEW;
    END IF;
    SELECT c.organization_id INTO parent_organization
      FROM chat_message m JOIN chat_channel c ON c.id = m.channel_id
     WHERE m.id = NEW.message_id;
    NEW.organization_id := COALESCE(parent_organization, NEW.organization_id);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_chat_channel_retention_organization
    BEFORE INSERT OR UPDATE OF course_id ON chat_channel_retention
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_chat_retention_decision_audit_organization
    BEFORE INSERT OR UPDATE OF course_id ON chat_channel_retention_decision_audit
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_chat_retention_processed_event_organization
    BEFORE INSERT OR UPDATE OF course_id ON chat_course_retention_processed_event
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_chat_retention_batch_organization
    BEFORE INSERT OR UPDATE OF course_id ON chat_retention_batch
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_chat_incident_organization
    BEFORE INSERT OR UPDATE OF course_id ON chat_incident
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_course_external_group_organization
    BEFORE INSERT OR UPDATE OF course_id ON course_external_group
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_course_external_bind_code_organization
    BEFORE INSERT OR UPDATE OF course_id ON course_external_bind_code
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_signals_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_signals
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_ai_scores_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_ai_scores
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_weekly_activity_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_weekly_activity
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_current_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_current
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_state_changes_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_state_changes
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_messages_sent_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_messages_sent
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();
CREATE TRIGGER trg_wellbeing_recalculations_organization
    BEFORE INSERT OR UPDATE OF course_id ON wellbeing_recalculations
    FOR EACH ROW EXECUTE FUNCTION set_course_owned_organization();

CREATE TRIGGER trg_chat_channel_retention_access_audit_organization
    BEFORE INSERT OR UPDATE OF channel_id ON chat_channel_retention_access_audit
    FOR EACH ROW EXECUTE FUNCTION set_channel_owned_organization();
CREATE TRIGGER trg_chat_incident_access_audit_organization
    BEFORE INSERT OR UPDATE OF incident_id ON chat_incident_access_audit
    FOR EACH ROW EXECUTE FUNCTION set_incident_owned_organization();
CREATE TRIGGER trg_chat_message_mention_organization
    BEFORE INSERT OR UPDATE OF message_id ON chat_message_mention
    FOR EACH ROW EXECUTE FUNCTION set_mention_owned_organization();


CREATE INDEX idx_chat_retention_batch_org_state_until
    ON chat_retention_batch (organization_id, state, retention_until ASC);
CREATE INDEX idx_chat_channel_retention_org_course
    ON chat_channel_retention (organization_id, course_id);
CREATE INDEX idx_chat_incident_org_course
    ON chat_incident (organization_id, course_id, opened_at DESC);
CREATE INDEX idx_course_external_group_org_course
    ON course_external_group (organization_id, course_id);
CREATE INDEX idx_wellbeing_signals_org_course
    ON wellbeing_signals (organization_id, course_id, active);
CREATE INDEX idx_wellbeing_current_org_course
    ON wellbeing_current (organization_id, course_id);

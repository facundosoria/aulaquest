-- Migration: V57__create_chat_incident_schema.sql
-- Description: Creates chat_incident and chat_incident_message tables and updates retention triggers (HU 5/3 - T01, RF-CHT-14, RF-CHT-08, RSK-12).

-- 1. Create chat_incident table
CREATE TABLE IF NOT EXISTS chat_incident (
    id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    origin_message_id UUID NOT NULL,
    reporter_id UUID,
    reason VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL,
    opened_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolved_by UUID,
    CONSTRAINT fk_chat_incident_origin_message FOREIGN KEY (origin_message_id)
        REFERENCES chat_message (id) ON DELETE CASCADE,
    CONSTRAINT ck_chat_incident_status CHECK (status IN ('ABIERTO', 'RESUELTO')),
    CONSTRAINT ck_chat_incident_reason CHECK (reason IN ('USER_REPORT', 'MODERATION_BLOCK'))
);

CREATE INDEX IF NOT EXISTS idx_chat_incident_course_status ON chat_incident (course_id, status);
CREATE INDEX IF NOT EXISTS idx_chat_incident_origin_message ON chat_incident (origin_message_id);
CREATE INDEX IF NOT EXISTS idx_chat_incident_channel_id ON chat_incident (channel_id);

-- 2. Create chat_incident_message relation table (BR-02, BR-03)
CREATE TABLE IF NOT EXISTS chat_incident_message (
    id UUID PRIMARY KEY,
    incident_id UUID NOT NULL,
    message_id UUID NOT NULL,
    role_in_incident VARCHAR(30) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_chat_incident_message_incident FOREIGN KEY (incident_id)
        REFERENCES chat_incident (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_incident_message_message FOREIGN KEY (message_id)
        REFERENCES chat_message (id) ON DELETE CASCADE,
    CONSTRAINT uq_chat_incident_message_incident_message UNIQUE (incident_id, message_id),
    CONSTRAINT ck_chat_incident_message_role CHECK (role_in_incident IN ('ORIGIN', 'PREVIOUS_CONTEXT', 'NEXT_CONTEXT'))
);

CREATE INDEX IF NOT EXISTS idx_chat_incident_message_incident_id ON chat_incident_message (incident_id);
CREATE INDEX IF NOT EXISTS idx_chat_incident_message_message_id ON chat_incident_message (message_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_chat_incident_message_role ON chat_incident_message (incident_id, role_in_incident);

-- 3. Extend chat_refresh_message_retained_by_incident to account for open chat incidents (BR-02)
CREATE OR REPLACE FUNCTION chat_refresh_message_retained_by_incident(p_message_id UUID) RETURNS VOID AS $$
DECLARE
    v_held BOOLEAN;
BEGIN
    IF p_message_id IS NULL THEN
        RETURN;
    END IF;
    v_held := EXISTS (
                  SELECT 1 FROM chat_moderation_incident i
                  WHERE i.message_id = p_message_id
                    AND (i.retention_hold = TRUE OR i.status = 'IN_APPEAL'))
              OR EXISTS (
                  SELECT 1 FROM chat_message_appeals a
                  WHERE a.message_id = p_message_id
                    AND a.appeal_status = 'PENDING')
              OR EXISTS (
                  SELECT 1 FROM chat_incident_message cim
                  JOIN chat_incident ci ON ci.id = cim.incident_id
                  WHERE cim.message_id = p_message_id
                    AND ci.status = 'ABIERTO');
    UPDATE chat_message
    SET retained_by_incident = v_held
    WHERE id = p_message_id
      AND retained_by_incident IS DISTINCT FROM v_held;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

-- 4. Triggers to synchronize retained_by_incident on chat_message
DROP TRIGGER IF EXISTS chat_incident_message_sync_retention ON chat_incident_message;
CREATE TRIGGER chat_incident_message_sync_retention
    AFTER INSERT OR UPDATE OR DELETE ON chat_incident_message
    FOR EACH ROW EXECUTE FUNCTION chat_sync_message_retained_by_incident();

CREATE OR REPLACE FUNCTION chat_sync_incident_status_retention() RETURNS TRIGGER AS $$
DECLARE
    r RECORD;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF NEW.status IS DISTINCT FROM OLD.status THEN
            FOR r IN SELECT message_id FROM chat_incident_message WHERE incident_id = NEW.id LOOP
                PERFORM chat_refresh_message_retained_by_incident(r.message_id);
            END LOOP;
        END IF;
    ELSIF TG_OP = 'DELETE' THEN
        FOR r IN SELECT message_id FROM chat_incident_message WHERE incident_id = OLD.id LOOP
            PERFORM chat_refresh_message_retained_by_incident(r.message_id);
        END LOOP;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

DROP TRIGGER IF EXISTS chat_incident_sync_status_retention ON chat_incident;
CREATE TRIGGER chat_incident_sync_status_retention
    AFTER UPDATE OR DELETE ON chat_incident
    FOR EACH ROW EXECUTE FUNCTION chat_sync_incident_status_retention();

-- Backfill idempotency
UPDATE chat_message m
SET retained_by_incident = TRUE
WHERE EXISTS (
    SELECT 1 FROM chat_incident_message cim
    JOIN chat_incident ci ON ci.id = cim.incident_id
    WHERE cim.message_id = m.id
      AND ci.status = 'ABIERTO'
);

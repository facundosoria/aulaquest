-- Rollback: U57__drop_chat_incident_schema.sql
-- Description: Reverts V57__create_chat_incident_schema.sql (HU 5/3 - T01).

-- 1. Drop triggers and trigger function
DROP TRIGGER IF EXISTS chat_incident_sync_status_retention ON chat_incident;
DROP FUNCTION IF EXISTS chat_sync_incident_status_retention();
DROP TRIGGER IF EXISTS chat_incident_message_sync_retention ON chat_incident_message;

-- 2. Drop tables and indexes
DROP INDEX IF EXISTS uq_chat_incident_message_role;
DROP TABLE IF EXISTS chat_incident_message;
DROP TABLE IF EXISTS chat_incident;

-- 3. Revert chat_refresh_message_retained_by_incident to V47 logic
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
                    AND a.appeal_status = 'PENDING');
    UPDATE chat_message
    SET retained_by_incident = v_held
    WHERE id = p_message_id
      AND retained_by_incident IS DISTINCT FROM v_held;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

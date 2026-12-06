-- Migration: V81__drop_chat_message_appeals.sql
-- Description: Removes the appeal circuit — chat_message_appeals table and its supporting
-- trigger and function clause (HU 3/11 - A1).

-- 1. Drop the trigger that kept retained_by_incident in sync on appeal changes (V47).
DROP TRIGGER IF EXISTS chat_message_appeals_sync_retention ON chat_message_appeals;

-- 2. Rebuild chat_refresh_message_retained_by_incident without the appeal leg (V47 / V57).
--    The appeal check (appeal_status = 'PENDING') is gone; the moderation-incident and
--    open-chat-incident checks remain.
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

-- 3. Drop the table (and its indexes; PostgreSQL drops them automatically).
DROP TABLE IF EXISTS chat_message_appeals;

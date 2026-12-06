-- Rollback for V81__drop_chat_message_appeals.sql
-- NOTE: a full restore requires re-running V47 (create chat_message_appeals) and V57 (trigger update).
-- This script only restores the function signature that V81 rewrote; the table and trigger
-- must be recreated from V47/V57 before this rollback is applied.

-- Restore chat_refresh_message_retained_by_incident with the appeal leg (V47/V57 version).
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
                    AND ci.status = 'ABIERTO')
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

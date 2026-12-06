-- Migration: V47__add_retention_class_to_chat_message.sql
-- Description: Adds retention_class and retained_by_incident to chat_message (HU 5/1 - T01, RF-CHT-08, RF-NFR-01).
--
-- OPERATIONAL & MAINTENANCE NOTE:
-- Expected Impact: Low-to-Medium depending on the total volume of chat_message rows in production.
-- Preflight checks before execution:
--   1. Verify row count: SELECT count(*) FROM chat_message;
--   2. In large datasets (> 10M rows), execute during a low-traffic window: the backfill UPDATEs run in
--      one transaction and lock the rows they touch.
--
-- No index is created for the purge. It runs once per archived course and reads one channel at a
-- time, which idx_chat_message_channel_created_at (channel_id, created_at) already narrows down; an
-- extra index would cost every insert for an operation that happens a few times per term, and
-- building it on a large table would block writes during the deploy.

-- 1. Add new columns
ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS retention_class VARCHAR(20);
ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS retained_by_incident BOOLEAN NOT NULL DEFAULT FALSE;

-- 2. Backfill existing rows according to their channel kind and author type.
-- The mapping mirrors MessageWriter.resolveRetentionClass (room kinds come from ConversationPolicy):
-- keep both in step when a room kind is added.

-- Messages written by an AI agent are classified as AI
UPDATE chat_message
SET retention_class = 'AI'
WHERE author_type = 'AGENT'
  AND retention_class IS NULL;

-- Messages in student-to-student pair or course group chats are SOCIAL
UPDATE chat_message m
SET retention_class = 'SOCIAL'
FROM chat_channel c
WHERE m.channel_id = c.id
  AND c.room_kind IN ('STUDENT_PAIR', 'GROUP')
  AND m.retention_class IS NULL;

-- Messages in academic/institutional channels (teacher-student, staff, admin) are ACADEMIC
UPDATE chat_message m
SET retention_class = 'ACADEMIC'
FROM chat_channel c
WHERE m.channel_id = c.id
  AND c.room_kind IN ('STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT')
  AND m.retention_class IS NULL;

-- Anything left unclassified is ACADEMIC, never SOCIAL: only SOCIAL rows are physically purged, so an
-- unknown row must fall on the side that keeps it (same default as MessageWriter).
UPDATE chat_message
SET retention_class = 'ACADEMIC'
WHERE retention_class IS NULL;

-- 3. Set NOT NULL and CHECK constraints on retention_class
ALTER TABLE chat_message ALTER COLUMN retention_class SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_chat_message_retention_class'
    ) THEN
        ALTER TABLE chat_message
            ADD CONSTRAINT ck_chat_message_retention_class
            CHECK (retention_class IN ('SOCIAL', 'ACADEMIC', 'AI'));
    END IF;
END $$;

-- 4. Keep retained_by_incident in step with incidents and appeals.
-- The database owns the flag: it is true while an incident holds the message (retention_hold, or
-- IN_APPEAL) or an appeal on it is PENDING. The triggers below recompute it whenever either table
-- changes, so it cannot go stale when a hold is placed or released, and the JPA entity maps it as
-- updatable = false so a stale entity cannot overwrite it.
-- The functions pin their search_path for the reason V24 gives: a function body resolves table names
-- against the caller's search_path, which the application does not set.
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

CREATE OR REPLACE FUNCTION chat_sync_message_retained_by_incident() RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        PERFORM chat_refresh_message_retained_by_incident(NEW.message_id);
    ELSIF TG_OP = 'DELETE' THEN
        PERFORM chat_refresh_message_retained_by_incident(OLD.message_id);
    ELSE
        PERFORM chat_refresh_message_retained_by_incident(OLD.message_id);
        IF NEW.message_id IS DISTINCT FROM OLD.message_id THEN
            PERFORM chat_refresh_message_retained_by_incident(NEW.message_id);
        END IF;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

DROP TRIGGER IF EXISTS chat_moderation_incident_sync_retention ON chat_moderation_incident;
CREATE TRIGGER chat_moderation_incident_sync_retention
    AFTER INSERT OR UPDATE OR DELETE ON chat_moderation_incident
    FOR EACH ROW EXECUTE FUNCTION chat_sync_message_retained_by_incident();

DROP TRIGGER IF EXISTS chat_message_appeals_sync_retention ON chat_message_appeals;
CREATE TRIGGER chat_message_appeals_sync_retention
    AFTER INSERT OR UPDATE OR DELETE ON chat_message_appeals
    FOR EACH ROW EXECUTE FUNCTION chat_sync_message_retained_by_incident();

-- Backfill with the same rule the triggers apply.
UPDATE chat_message m
SET retained_by_incident = TRUE
WHERE EXISTS (
    SELECT 1 FROM chat_moderation_incident i
    WHERE i.message_id = m.id
      AND (i.retention_hold = TRUE OR i.status = 'IN_APPEAL')
)
OR EXISTS (
    SELECT 1 FROM chat_message_appeals a
    WHERE a.message_id = m.id
      AND a.appeal_status = 'PENDING'
);

-- 5. Update immutability trigger to protect retention_class (BR-01, BR-04).
-- CREATE OR REPLACE resets the function's settings, so the search_path V24 pinned is pinned again.
CREATE OR REPLACE FUNCTION chat_guard_message_immutable_columns() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.id <> OLD.id
        OR NEW.channel_id <> OLD.channel_id
        OR NEW.author_id <> OLD.author_id
        OR NEW.author_type <> OLD.author_type
        OR NEW.author_role <> OLD.author_role
        OR NEW.content <> OLD.content
        OR NEW.created_at <> OLD.created_at
        OR NEW.parent_message_id IS DISTINCT FROM OLD.parent_message_id
        OR NEW.reply_type <> OLD.reply_type
        OR NEW.retention_class <> OLD.retention_class
    THEN
        RAISE EXCEPTION 'chat_message % is immutable: content, author, channel, parent, created_at and retention_class cannot change',
            OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

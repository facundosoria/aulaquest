-- Migration: V67__add_retention_until_to_chat_message.sql
-- Description: Adds retention_until column to chat_message and enforces immutability and retention protection guards (HU 5/4 - T02, RF-CHT-08, RF-IA-02).

-- 1. Add retention_until column
ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS retention_until TIMESTAMP WITH TIME ZONE;

-- 2. Index for retention expiration queries and decision tray batches (HU 5/4 - T02, HU 5/5)
CREATE INDEX IF NOT EXISTS idx_chat_message_retention_until
    ON chat_message (retention_until)
    WHERE retention_until IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_chat_message_retention_class_until
    ON chat_message (retention_class, retention_until);

-- 3. Update immutable columns guard to freeze retention_until once assigned (BR-02, RF-IA-02)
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
        OR NEW.invocation_id IS DISTINCT FROM OLD.invocation_id
        OR (OLD.retention_until IS NOT NULL AND NEW.retention_until IS DISTINCT FROM OLD.retention_until)
    THEN
        RAISE EXCEPTION 'chat_message % is immutable: content, author, channel, parent, created_at, retention_class, invocation_id and retention_until cannot change',
            OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

-- 4. Update retention protection trigger to guard AI interactions under retention against edit and delete (BR-03)
CREATE OR REPLACE FUNCTION chat_guard_message_retention_protection()
RETURNS TRIGGER AS $$
BEGIN
    -- Allow internal anonymization service (HU 5/2 - T04, BR-02)
    IF NULLIF(current_setting('chat.anonymization_in_progress', true), '') = 'true'
       OR CURRENT_USER = 'anonymization_service' THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        ELSE
            RETURN NEW;
        END IF;
    END IF;

    -- For UPDATE, only inspect if content is being changed
    IF TG_OP = 'UPDATE' AND (NEW.content IS NOT DISTINCT FROM OLD.content) THEN
        RETURN NEW;
    END IF;

    -- Check if the channel is under active academic retention OR message is AI under retention (HU 5/4 - T02, BR-03)
    IF EXISTS (
        SELECT 1 FROM chat_channel_retention r
        WHERE r.channel_id = OLD.channel_id
          AND r.retention_status IN ('VIGENTE', 'PENDIENTE_DE_DECISION', 'EXTENDIDO')
    ) OR (
        OLD.retention_class = 'AI' AND (OLD.retained = TRUE OR OLD.retention_until IS NOT NULL)
    ) THEN
        IF TG_OP = 'DELETE' THEN
            RAISE EXCEPTION 'chat_message % in channel % is under retention and cannot be deleted',
                OLD.id, OLD.channel_id
                USING ERRCODE = 'check_violation';
        ELSE
            RAISE EXCEPTION 'chat_message % in channel % is under retention and cannot be modified',
                OLD.id, OLD.channel_id
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    ELSE
        RETURN NEW;
    END IF;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

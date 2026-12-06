-- Rollback: U86__decrypt_chat_message_content.sql
-- Description: Undoes V86. Run it only after the content was decrypted back to plain text: the
-- 2000-character limit returns, and ciphertext does not fit it.

ALTER TABLE chat_message DROP CONSTRAINT ck_chat_message_content_stored_length;
ALTER TABLE chat_message ALTER COLUMN content TYPE VARCHAR(2000);
ALTER TABLE chat_message ADD CONSTRAINT ck_chat_message_content_length
    CHECK (char_length(content) BETWEEN 1 AND 2000);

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

-- Migration: V86__encrypt_chat_message_content.sql
-- Description: chat_message.content is stored encrypted (AES-256-GCM, done by the application).
--
-- The value is enc:v1:{keyId}:{base64}. 2000 characters of text become up to ~8100 characters
-- once encrypted, so the column becomes TEXT with a 9000-character ceiling. The 2000-character
-- limit of the text itself is enforced by the application, both in the send path and right before
-- the insert. The keys live in the environment of each deployment, never here.
--
-- The immutability guards keep rejecting any change of what was said. The only exception is the
-- encryption backfill, which marks its transaction with chat.content_encryption = 'true', and even
-- then only two rewrites pass: plain text that becomes ciphertext, and ciphertext that moves to a
-- different key (rotation). Swapping one ciphertext for another of the same key never passes, and
-- the application binds every ciphertext to its message id and channel, so a value copied from
-- another row does not decrypt.
--
-- Numbering: V80 to V85 are taken by open pull requests (the moderation history chain of #275 and
-- the organization scope of tema-01), so this one is V86.

ALTER TABLE chat_message DROP CONSTRAINT ck_chat_message_content_length;
ALTER TABLE chat_message ALTER COLUMN content TYPE TEXT;
-- 2000 characters of text are at most ~8100 once encrypted; anything longer is not a message.
ALTER TABLE chat_message ADD CONSTRAINT ck_chat_message_content_stored_length
    CHECK (char_length(content) BETWEEN 1 AND 9000);

CREATE OR REPLACE FUNCTION chat_guard_message_immutable_columns() RETURNS TRIGGER AS $$
DECLARE
    -- The encryption backfill rewrites content as ciphertext of the same text. It is the only
    -- writer allowed to change the column, and only while it sets this flag in its transaction.
    -- COALESCE matters: an unset setting is NULL, and a NULL here would let any change through.
    encryption_rewrite BOOLEAN := COALESCE(current_setting('chat.content_encryption', true), '') = 'true'
        AND NEW.content LIKE 'enc:v1:%'
        AND (OLD.content NOT LIKE 'enc:v1:%'
             OR split_part(NEW.content, ':', 3) <> split_part(OLD.content, ':', 3));
BEGIN
    IF NEW.id <> OLD.id
        OR NEW.channel_id <> OLD.channel_id
        OR NEW.author_id <> OLD.author_id
        OR NEW.author_type <> OLD.author_type
        OR NEW.author_role <> OLD.author_role
        OR (NEW.content <> OLD.content AND NOT encryption_rewrite)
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

    -- For UPDATE, only inspect if content is being changed. Re-encrypting the same text is not a
    -- change of what was said, so a retained message is still rewritten by the backfill.
    IF TG_OP = 'UPDATE' AND (NEW.content IS NOT DISTINCT FROM OLD.content
            OR (COALESCE(current_setting('chat.content_encryption', true), '') = 'true'
                AND NEW.content LIKE 'enc:v1:%'
                AND (OLD.content NOT LIKE 'enc:v1:%'
                     OR split_part(NEW.content, ':', 3) <> split_part(OLD.content, ':', 3)))) THEN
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

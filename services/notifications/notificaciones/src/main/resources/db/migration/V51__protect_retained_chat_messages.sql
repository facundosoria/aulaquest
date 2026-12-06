-- Migration: V51__protect_retained_chat_messages.sql
-- Description: Trigger preventing body update and deletion of messages under active retention (HU 5/2 - T04).

-- 1. Update immutable columns guard to allow internal anonymization process (BR-02)
CREATE OR REPLACE FUNCTION chat_guard_message_immutable_columns()
RETURNS TRIGGER AS $$
BEGIN
    -- Allow internal anonymization service (HU 5/2 - T04, BR-02)
    IF NULLIF(current_setting('chat.anonymization_in_progress', true), '') = 'true'
       OR CURRENT_USER = 'anonymization_service' THEN
        RETURN NEW;
    END IF;

    IF NEW.id <> OLD.id
        OR NEW.channel_id <> OLD.channel_id
        OR NEW.author_id <> OLD.author_id
        OR NEW.author_type <> OLD.author_type
        OR NEW.author_role <> OLD.author_role
        OR NEW.content <> OLD.content
        OR NEW.created_at <> OLD.created_at
        OR NEW.parent_message_id IS DISTINCT FROM OLD.parent_message_id
        OR NEW.reply_type <> OLD.reply_type
    THEN
        RAISE EXCEPTION 'chat_message % is immutable: content, author, channel, parent and created_at cannot change',
            OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 2. Guard against message body updates and deletions when channel is under active retention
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

    -- Check if the channel is under active academic retention
    IF EXISTS (
        SELECT 1 FROM chat_channel_retention r
        WHERE r.channel_id = OLD.channel_id
          AND r.retention_status IN ('VIGENTE', 'PENDIENTE_DE_DECISION', 'EXTENDIDO')
    ) THEN
        IF TG_OP = 'DELETE' THEN
            RAISE EXCEPTION 'chat_message % in channel % is under academic retention and cannot be deleted',
                OLD.id, OLD.channel_id
                USING ERRCODE = 'check_violation';
        ELSE
            RAISE EXCEPTION 'chat_message % in channel % is under academic retention and cannot be modified',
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
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_chat_message_retention_protection ON chat_message;
CREATE TRIGGER trg_chat_message_retention_protection
    BEFORE UPDATE OR DELETE ON chat_message
    FOR EACH ROW EXECUTE FUNCTION chat_guard_message_retention_protection();

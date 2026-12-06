-- Rollback: U67__drop_retention_until_from_chat_message.sql
-- Description: Reverts retention protection triggers, drops indexes and retention_until column (HU 5/4 - T02).

-- 1. Restore previous retention protection trigger function from V51
CREATE OR REPLACE FUNCTION chat_guard_message_retention_protection()
RETURNS TRIGGER AS $$
BEGIN
    IF NULLIF(current_setting('chat.anonymization_in_progress', true), '') = 'true'
       OR CURRENT_USER = 'anonymization_service' THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        ELSE
            RETURN NEW;
        END IF;
    END IF;

    IF TG_OP = 'UPDATE' AND (NEW.content IS NOT DISTINCT FROM OLD.content) THEN
        RETURN NEW;
    END IF;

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

-- 2. Restore previous immutable columns trigger function from V66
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
    THEN
        RAISE EXCEPTION 'chat_message % is immutable: content, author, channel, parent, created_at, retention_class and invocation_id cannot change',
            OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql SET search_path = "${flyway:defaultSchema}", pg_temp;

-- 3. Drop indexes
DROP INDEX IF EXISTS idx_chat_message_retention_class_until;
DROP INDEX IF EXISTS idx_chat_message_retention_until;

-- 4. Drop column
ALTER TABLE chat_message DROP COLUMN IF EXISTS retention_until;

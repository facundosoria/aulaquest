-- Rollback: U66__drop_invocation_id_from_chat_message.sql
-- Description: Reverts V66 by removing invocation_id index and column, and restoring previous trigger.

DROP INDEX IF EXISTS idx_chat_message_invocation_id;
ALTER TABLE chat_message DROP COLUMN IF EXISTS invocation_id;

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

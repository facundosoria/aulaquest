-- Migration: V66__add_invocation_id_to_chat_message.sql
-- Description: Adds invocation_id column to chat_message and protects it in immutability guard (HU 5/4 - T01, RF-CHT-08, RF-IA-02).

-- 1. Add invocation_id column
ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS invocation_id UUID;

-- 2. Index for queries by invocation unit (pair prompt-response)
CREATE INDEX IF NOT EXISTS idx_chat_message_invocation_id ON chat_message (invocation_id);

-- 3. Update immutability trigger to also guard invocation_id from being updated (BR-01, RF-IA-02).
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

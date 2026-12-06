-- Rollback: U47__drop_retention_class_from_chat_message.sql
-- Description: Reverts V47__add_retention_class_to_chat_message.sql (HU 5/1 - T01).
-- Run connected to the chat schema (search_path set to it): the functions are re-pinned to it.

-- 1. Revert immutability trigger to previous definition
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
    THEN
        RAISE EXCEPTION 'chat_message % is immutable: content, author, channel, parent and created_at cannot change',
            OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
ALTER FUNCTION chat_guard_message_immutable_columns() SET search_path FROM CURRENT;

-- 2. Drop the retained_by_incident sync triggers and functions
DROP TRIGGER IF EXISTS chat_moderation_incident_sync_retention ON chat_moderation_incident;
DROP TRIGGER IF EXISTS chat_message_appeals_sync_retention ON chat_message_appeals;
DROP FUNCTION IF EXISTS chat_sync_message_retained_by_incident();
DROP FUNCTION IF EXISTS chat_refresh_message_retained_by_incident(UUID);

-- 3. Drop the purge index created by earlier drafts of V46, if a database still has it
DROP INDEX IF EXISTS idx_chat_message_retention_purge;

-- 4. Drop constraint and columns
ALTER TABLE chat_message DROP CONSTRAINT IF EXISTS ck_chat_message_retention_class;
ALTER TABLE chat_message DROP COLUMN IF EXISTS retention_class;
ALTER TABLE chat_message DROP COLUMN IF EXISTS retained_by_incident;

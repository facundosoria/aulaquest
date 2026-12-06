-- Rollback: U51__drop_chat_message_retention_protection.sql
-- Description: Reverts V51__protect_retained_chat_messages.sql (HU 5/2 - T04).

DROP TRIGGER IF EXISTS trg_chat_message_retention_protection ON chat_message;
DROP FUNCTION IF EXISTS chat_guard_message_retention_protection();

-- Restore original immutable columns guard from V20
CREATE OR REPLACE FUNCTION chat_guard_message_immutable_columns()
RETURNS TRIGGER AS $$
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

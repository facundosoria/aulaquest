DROP INDEX IF EXISTS idx_chat_message_published_at;

ALTER TABLE chat_message
    DROP COLUMN IF EXISTS published_at;

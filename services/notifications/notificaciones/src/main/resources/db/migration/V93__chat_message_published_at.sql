-- When a message has been shown to the room, later blocks keep a tombstone instead of vanishing.

ALTER TABLE chat_message
    ADD COLUMN published_at TIMESTAMP WITH TIME ZONE;

UPDATE chat_message
   SET published_at = created_at
 WHERE moderation_status = 'ALLOWED'
   AND published_at IS NULL;

CREATE INDEX idx_chat_message_published_at
    ON chat_message (channel_id, published_at)
 WHERE published_at IS NOT NULL;

-- A campaign now keeps a thread of messages instead of a single body.
CREATE TABLE chat_broadcast_message (
    id UUID NOT NULL,
    broadcast_id UUID NOT NULL,
    body TEXT NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL,
    recipient_count INTEGER NOT NULL DEFAULT 0,
    sent_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT pk_chat_broadcast_message PRIMARY KEY (id),
    CONSTRAINT fk_chat_broadcast_message_campaign
        FOREIGN KEY (broadcast_id) REFERENCES chat_broadcast (id) ON DELETE CASCADE
);

CREATE INDEX idx_chat_broadcast_message_campaign
    ON chat_broadcast_message (broadcast_id, sent_at DESC);

-- Existing campaigns become the first message of their own thread.
INSERT INTO chat_broadcast_message (id, broadcast_id, body, sent_at, recipient_count, sent_count,
                                    failed_count)
SELECT gen_random_uuid(), id, body, created_at, total_recipients, sent_count, failed_count
FROM chat_broadcast;

ALTER TABLE chat_broadcast_recipient
    ADD COLUMN broadcast_message_id UUID;

UPDATE chat_broadcast_recipient recipient
SET broadcast_message_id = message.id
FROM chat_broadcast_message message
WHERE message.broadcast_id = recipient.broadcast_id;

ALTER TABLE chat_broadcast_recipient
    ALTER COLUMN broadcast_message_id SET NOT NULL;

ALTER TABLE chat_broadcast_recipient
    DROP CONSTRAINT uq_chat_broadcast_recipient;

ALTER TABLE chat_broadcast_recipient
    ADD CONSTRAINT uq_chat_broadcast_recipient_message
        UNIQUE (broadcast_message_id, user_id, course_id);

ALTER TABLE chat_broadcast_recipient
    ADD CONSTRAINT fk_chat_broadcast_recipient_message
        FOREIGN KEY (broadcast_message_id) REFERENCES chat_broadcast_message (id) ON DELETE CASCADE;

CREATE INDEX idx_chat_broadcast_recipient_message
    ON chat_broadcast_recipient (broadcast_message_id);

ALTER TABLE chat_broadcast
    DROP COLUMN body,
    DROP COLUMN total_recipients,
    DROP COLUMN sent_count,
    DROP COLUMN failed_count;

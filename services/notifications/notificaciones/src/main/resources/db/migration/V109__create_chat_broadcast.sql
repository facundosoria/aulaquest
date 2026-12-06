-- Durable diffusion campaigns and their per-recipient delivery results.
CREATE TABLE chat_broadcast (
    id UUID NOT NULL,
    sender_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    body TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    total_recipients INTEGER NOT NULL DEFAULT 0,
    sent_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT pk_chat_broadcast PRIMARY KEY (id)
);

CREATE INDEX idx_chat_broadcast_sender_created
    ON chat_broadcast (sender_id, created_at DESC);

CREATE TABLE chat_broadcast_recipient (
    id UUID NOT NULL,
    broadcast_id UUID NOT NULL,
    user_id UUID NOT NULL,
    course_id UUID NOT NULL,
    channel_id UUID,
    message_id UUID,
    status VARCHAR(20) NOT NULL,
    error VARCHAR(500),
    CONSTRAINT pk_chat_broadcast_recipient PRIMARY KEY (id),
    CONSTRAINT fk_chat_broadcast_recipient_campaign
        FOREIGN KEY (broadcast_id) REFERENCES chat_broadcast (id) ON DELETE CASCADE,
    CONSTRAINT uq_chat_broadcast_recipient UNIQUE (broadcast_id, user_id, course_id)
);

CREATE INDEX idx_chat_broadcast_recipient_campaign
    ON chat_broadcast_recipient (broadcast_id);

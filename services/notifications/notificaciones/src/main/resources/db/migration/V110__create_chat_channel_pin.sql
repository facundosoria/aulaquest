-- Up to three pinned messages per course group channel.
CREATE TABLE chat_channel_pin (
    id UUID NOT NULL,
    channel_id UUID NOT NULL,
    message_id UUID NOT NULL,
    pinned_by UUID NOT NULL,
    pinned_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_chat_channel_pin PRIMARY KEY (id),
    CONSTRAINT uq_chat_channel_pin UNIQUE (channel_id, message_id),
    CONSTRAINT fk_chat_channel_pin_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_channel_pin_message
        FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE
);

CREATE INDEX idx_chat_channel_pin_channel
    ON chat_channel_pin (channel_id, pinned_at DESC);

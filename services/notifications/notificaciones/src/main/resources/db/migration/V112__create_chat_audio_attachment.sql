-- Audio files uploaded for chat messages. The file itself lives in the configured storage volume.
CREATE TABLE chat_audio_attachment (
    id UUID NOT NULL,
    channel_id UUID NOT NULL,
    uploader_id UUID NOT NULL,
    storage_key VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255),
    mime_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    duration_ms INTEGER,
    message_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_chat_audio_attachment PRIMARY KEY (id),
    CONSTRAINT uq_chat_audio_attachment_key UNIQUE (storage_key),
    CONSTRAINT uq_chat_audio_attachment_message UNIQUE (message_id),
    CONSTRAINT fk_chat_audio_attachment_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_audio_attachment_message
        FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE
);

CREATE INDEX idx_chat_audio_attachment_channel ON chat_audio_attachment (channel_id);

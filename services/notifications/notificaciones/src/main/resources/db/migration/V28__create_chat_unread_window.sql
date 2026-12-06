CREATE TABLE chat_unread_window (
    recipient_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    sender_id UUID NOT NULL,
    room_kind VARCHAR(40) NOT NULL,
    unread_count INTEGER NOT NULL,
    window_started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_chat_unread_window PRIMARY KEY (recipient_id, channel_id),
    CONSTRAINT ck_chat_unread_window_room_kind
        CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT')),
    CONSTRAINT ck_chat_unread_window_count CHECK (unread_count > 0),
    CONSTRAINT ck_chat_unread_window_expiry CHECK (expires_at >= window_started_at)
);

CREATE INDEX idx_chat_unread_window_expires_at
    ON chat_unread_window (expires_at);

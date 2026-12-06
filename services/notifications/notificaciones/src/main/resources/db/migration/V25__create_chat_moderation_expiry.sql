CREATE TABLE chat_moderation_expiry (
    message_id UUID PRIMARY KEY REFERENCES chat_message (id),
    expired_at TIMESTAMP NOT NULL
);

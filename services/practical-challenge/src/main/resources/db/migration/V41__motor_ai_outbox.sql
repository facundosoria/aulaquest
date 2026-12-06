CREATE TABLE motor_ai_outbox (
    id UUID PRIMARY KEY,
    attempt_id VARCHAR(36) NOT NULL,
    identity_key VARCHAR(64) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    body TEXT NOT NULL,
    traceparent VARCHAR(55) NOT NULL,
    request_id VARCHAR(200) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts INTEGER NOT NULL,
    last_error VARCHAR(100),
    UNIQUE (attempt_id, identity_key)
);
CREATE INDEX motor_ai_outbox_pending_idx ON motor_ai_outbox (status, next_attempt_at, created_at);

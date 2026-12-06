CREATE TABLE integration_outbox_event (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    topic VARCHAR(255) NOT NULL,
    message_key VARCHAR(512) NOT NULL,
    payload TEXT NOT NULL,
    headers_json TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMP WITH TIME ZONE,
    lock_token UUID
);

CREATE INDEX ix_integration_outbox_dispatch
    ON integration_outbox_event (available_at, created_at)
    WHERE published_at IS NULL;

CREATE INDEX ix_integration_outbox_expired_lock
    ON integration_outbox_event (locked_until)
    WHERE published_at IS NULL AND locked_until IS NOT NULL;

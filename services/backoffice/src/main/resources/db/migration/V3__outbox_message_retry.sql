-- US-02 T3: retry tracking for the Outbox publisher (exponential backoff + DLT).
-- next_attempt_at NULL means the row is ready to be published now.
ALTER TABLE administration.outbox_message
    ADD COLUMN retry_count     INTEGER   NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMPTZ;

CREATE INDEX idx_outbox_message_retry_ready
    ON administration.outbox_message (status, next_attempt_at);
-- Attempt expiration snapshot and scheduled outbox events.
-- The resolution time limit itself lives on challenge_version since V30;
-- this migration only adds the per-attempt snapshot and the deferred publish time.

ALTER TABLE attempt
    ADD COLUMN expires_at TIMESTAMP NULL;

ALTER TABLE outbox_event
    ADD COLUMN publish_at TIMESTAMP NULL;

CREATE INDEX idx_outbox_scheduled
    ON outbox_event (publish_at, created_at)
    WHERE status IN ('PENDING', 'PUBLISHING', 'FAILED');

-- The notifications outbox poller read every PENDING row on each tick, with no lock between
-- replicas and no pause between retries. A broker outage burned the whole attempt budget in seconds
-- and left the rows FAILED for good. It now claims a bounded batch of rows that are due, and a row
-- that could not be sent waits for its next attempt instead of being tried again on the next tick.
ALTER TABLE outbox_event ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE outbox_event ADD COLUMN last_error VARCHAR(500);

-- Rows that already exist are due right away.
UPDATE outbox_event SET next_attempt_at = created_at WHERE next_attempt_at IS NULL;

ALTER TABLE outbox_event ALTER COLUMN next_attempt_at SET NOT NULL;

-- The poller asks one question: which events still have to go out, oldest first, that are due now.
-- A partial index answers exactly that and stops growing once a row is published.
CREATE INDEX idx_outbox_event_pending
    ON outbox_event (next_attempt_at, created_at)
    WHERE status = 'PENDING';

-- Retry bookkeeping of the platform event outbox: failed deliveries wait longer each time
-- (5 s doubling up to 5 min, never given up) instead of being retried every cycle.
-- Rows already stored have no failures yet and are due immediately.
ALTER TABLE platform_event_outbox
    ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;

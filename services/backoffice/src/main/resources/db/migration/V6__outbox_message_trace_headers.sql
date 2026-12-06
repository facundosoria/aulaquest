-- US-02 T11: trace context of the HTTP request that produced the event.
-- The Outbox publisher re-emits both values as Kafka headers (X-Request-Id, traceparent);
-- the event envelope stored in payload is never altered.
-- NULL means the row was written outside an HTTP request.
-- TEXT on purpose: the row is inserted in the same transaction as the business change,
-- so an unexpectedly long header must never make that change fail.
ALTER TABLE administration.outbox_message
    ADD COLUMN request_id  TEXT,
    ADD COLUMN traceparent TEXT;

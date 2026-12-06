-- US-02 T1a: Transactional Outbox table for the administration context.
-- The payload column stores the complete, already serialized event envelope
-- (eventId, eventType, eventVersion, timestamp, producer, payload) as required
-- by the platform standard (KAFKA_EVENT_STANDARD.md, sections 5 to 11).
-- The envelope is built at write time by the business transaction (US-01 T4);
-- the publisher only forwards it, so no envelope field is duplicated as a column.

CREATE SCHEMA IF NOT EXISTS administration;

CREATE TABLE administration.outbox_message (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type  VARCHAR(100)  NOT NULL,
    aggregate_id    VARCHAR(100)  NOT NULL,
    -- Kafka Message Key: the parameter key, to keep per-parameter ordering (CA4).
    param_key       VARCHAR(150)  NOT NULL,
    -- Queryable copy of the envelope eventType, for observability.
    event_type      VARCHAR(100)  NOT NULL,
    payload         TEXT          NOT NULL,
    status          VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    published_at    TIMESTAMPTZ
);

CREATE INDEX idx_outbox_message_status_created_at
    ON administration.outbox_message (status, created_at);

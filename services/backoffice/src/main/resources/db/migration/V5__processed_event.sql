-- US-08 T1: single deduplication table shared by every Kafka consumer.
-- The mono-module decision (one datasource, two logical schemas) collapses the
-- two ProcessedEvent tables of the original plan into this one, told apart by
-- the consumer column, so the ingestion consumers (US-08) and the reference
-- consumer of the outbox cycle (US-02) do not need a table each.
--
-- Deduplication is the UNIQUE (consumer, event_id): a redelivery of the same
-- envelope eventId to the same consumer cannot be inserted twice. The same
-- eventId reaching a different consumer is a distinct fact and is allowed.
--
-- aggregate_key + event_version support the second rule of US-02 CA: an event
-- carrying a version older than the last one already applied for that key is
-- stale and must be discarded even though its eventId is new.

CREATE SCHEMA IF NOT EXISTS reporting;

CREATE TABLE reporting.processed_event (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Logical name of the consumer that processed the event, e.g. challenge-events.
    consumer        VARCHAR(100) NOT NULL,
    -- eventId carried by the envelope.
    event_id        VARCHAR(100) NOT NULL,
    -- eventType carried by the envelope, kept for observability.
    event_type      VARCHAR(100) NOT NULL,
    -- Topic the event was read from.
    source_topic    VARCHAR(150) NOT NULL,
    -- Key the version ordering applies to, e.g. the parameter key. Null when
    -- the event carries no per-entity ordering.
    aggregate_key   VARCHAR(150),
    -- Version carried by the event, null when the producer sends none.
    event_version   INTEGER,
    processed_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_processed_event_consumer_event UNIQUE (consumer, event_id)
);

-- Lookup of the last version applied per consumer and key.
CREATE INDEX idx_processed_event_consumer_aggregate
    ON reporting.processed_event (consumer, aggregate_key, event_version);

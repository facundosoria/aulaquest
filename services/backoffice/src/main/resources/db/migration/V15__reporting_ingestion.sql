-- S7 (HU08/HU10): storage behind the ingestion monitor and the freshness check.
--
-- ingested_event keeps every event the Backoffice accepted from another team,
-- one row per accepted envelope. It feeds GET /api/reports/ingestion/events.
-- It is append-only: the rows are the record of what arrived, so UPDATE and
-- DELETE are rejected by a trigger instead of by convention.
--
-- ingestion_counter holds one row per source team with the running totals
-- and the instant of the last accepted event. IngestionStatsQuery reads it and
-- computes freshness at read time (now - last_event_at > PAR-23), so no stale
-- flag is stored here.

CREATE SCHEMA IF NOT EXISTS reporting;

CREATE TABLE reporting.ingested_event (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    -- eventId carried by the envelope.
    event_id        VARCHAR(100) NOT NULL,
    -- Team that published the event, e.g. T02 or T03.
    source_team     VARCHAR(50)  NOT NULL,
    -- Topic the event was read from.
    topic           VARCHAR(150) NOT NULL,
    -- eventType carried by the envelope.
    event_type      VARCHAR(100) NOT NULL,
    -- producer carried by the envelope.
    producer        VARCHAR(100) NOT NULL,
    -- Envelope timestamp, set by the producer.
    occurred_at     TIMESTAMPTZ  NOT NULL,
    -- Instant the Backoffice consumer accepted the event.
    received_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- Raw envelope payload, kept as received.
    payload         JSONB,

    -- The same event read twice from the same topic is one fact, not two.
    CONSTRAINT uk_ingested_event_topic_event UNIQUE (topic, event_id),
    CONSTRAINT ck_ingested_event_source_team_not_blank CHECK (btrim(source_team) <> '')
);

-- Latest events, overall and per source team (ORDER BY received_at DESC LIMIT n).
CREATE INDEX idx_ingested_event_received_at
    ON reporting.ingested_event (received_at DESC);
CREATE INDEX idx_ingested_event_source_team_received_at
    ON reporting.ingested_event (source_team, received_at DESC);

-- No shared prevent_mutation() exists in this service, so the reporting
-- schema gets its own.
CREATE OR REPLACE FUNCTION reporting.prevent_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'append-only table %.% cannot be changed', TG_TABLE_SCHEMA, TG_TABLE_NAME;
END;
$$;

CREATE TRIGGER ingested_event_append_only
    BEFORE UPDATE OR DELETE ON reporting.ingested_event
    FOR EACH ROW EXECUTE FUNCTION reporting.prevent_mutation();

CREATE TABLE reporting.ingestion_counter (
    -- Team that publishes the events, e.g. T02 or T03.
    source_team           VARCHAR(50) PRIMARY KEY,
    -- Events accepted and recorded in ingested_event.
    events_processed      BIGINT      NOT NULL DEFAULT 0,
    -- Redeliveries discarded by the eventId deduplication.
    duplicates_discarded  BIGINT      NOT NULL DEFAULT 0,
    -- Malformed events sent to the Dead Letter Topic.
    dead_lettered         BIGINT      NOT NULL DEFAULT 0,
    -- Instant of the last accepted event; null while the team never published.
    last_event_at         TIMESTAMPTZ,

    CONSTRAINT ck_ingestion_counter_source_team_not_blank CHECK (btrim(source_team) <> ''),
    CONSTRAINT ck_ingestion_counter_events_processed CHECK (events_processed >= 0),
    CONSTRAINT ck_ingestion_counter_duplicates_discarded CHECK (duplicates_discarded >= 0),
    CONSTRAINT ck_ingestion_counter_dead_lettered CHECK (dead_lettered >= 0)
);

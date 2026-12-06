-- =========================================================================
-- V155: Ingestion failures (ingestion monitor, docs: auditoria-monitor-ingesta)
-- Until now a failed record only added one to ingestion_counter.dead_lettered: the
-- reason travelled in the x-dlt-reason header of the DLT, a topic of the producer,
-- and nothing in the Backoffice said which record failed or why. Each failure is
-- now one row here, written in the same transaction as the counter.
--
-- Two kinds of failure:
--   * dead_lettered = TRUE: the consumer rejected the record and sent it to the DLT
--     (malformed envelope, missing identifiers, organization that does not match its
--     trusted context, unusable payload). Each one is also
--     counted in ingestion_counter.dead_lettered.
--   * dead_lettered = FALSE: the processing threw and the retries ran out (database,
--     projection); the error handler skips the record. Not counted in dead_lettered.
--
-- No payload is kept: some topics carry student data, and the DLT already holds
-- the record. A failure is RECOVERED when the same event_id of the same team is
-- processed later (a producer that resends the fixed event).
-- Failures before V155 exist only as ingestion_counter.dead_lettered.
--
-- organization_id is the organization the consumer resolved for the record (V150). It is
-- null when the record failed before its organization was resolved or its organization
-- did not match the trusted context: those rows are only shown to the platform, never to
-- an organization account. A failure is only recovered by an event of its own
-- organization, or by any event when it has none.
-- =========================================================================

CREATE TABLE IF NOT EXISTS reporting.ingestion_failure (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    source_team     VARCHAR(50)  NOT NULL,
    topic           VARCHAR(150) NOT NULL,
    kafka_partition INTEGER      NOT NULL,
    kafka_offset    BIGINT       NOT NULL,
    record_key      VARCHAR(150),
    -- Envelope fields, null when the record could not be read that far.
    event_id        VARCHAR(100),
    event_type      VARCHAR(100),
    producer        VARCHAR(100),
    organization_id UUID,
    consumer        VARCHAR(100) NOT NULL,
    stage           VARCHAR(20)  NOT NULL,
    reason_code     VARCHAR(40)  NOT NULL,
    detail          VARCHAR(500),
    dead_lettered   BOOLEAN      NOT NULL,
    attempts        INTEGER      NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    failed_at       TIMESTAMPTZ  NOT NULL,
    recovered_at    TIMESTAMPTZ,

    CONSTRAINT ck_ingestion_failure_source_team_not_blank CHECK (btrim(source_team) <> ''),
    CONSTRAINT ck_ingestion_failure_stage
        CHECK (stage IN ('ENVELOPE', 'PAYLOAD', 'PROCESSING')),
    CONSTRAINT ck_ingestion_failure_reason_code CHECK (reason_code IN (
        'MALFORMED_ENVELOPE', 'MISSING_IDENTIFIERS', 'MISSING_PRODUCER',
        'ORGANIZATION_MISMATCH', 'INVALID_PAYLOAD', 'PROCESSING_ERROR')),
    CONSTRAINT ck_ingestion_failure_status CHECK (status IN ('FAILED', 'RECOVERED')),
    CONSTRAINT ck_ingestion_failure_attempts CHECK (attempts > 0),
    CONSTRAINT ck_ingestion_failure_recovered
        CHECK ((status = 'RECOVERED') = (recovered_at IS NOT NULL))
);

-- Error list, overall and per team, newest first within a period.
CREATE INDEX IF NOT EXISTS idx_ingestion_failure_failed_at
    ON reporting.ingestion_failure (failed_at DESC);
CREATE INDEX IF NOT EXISTS idx_ingestion_failure_team_failed_at
    ON reporting.ingestion_failure (source_team, failed_at DESC);
-- Error list of an organization account.
CREATE INDEX IF NOT EXISTS idx_ingestion_failure_org_failed_at
    ON reporting.ingestion_failure (organization_id, failed_at DESC);
-- Recovery lookup when an event is processed: only the open failures of its id.
CREATE INDEX IF NOT EXISTS idx_ingestion_failure_open_event
    ON reporting.ingestion_failure (source_team, event_id, organization_id)
    WHERE status = 'FAILED';
-- Period counts of processed events per type (overview of the monitor).
CREATE INDEX IF NOT EXISTS idx_ingested_event_team_type_received_at
    ON reporting.ingested_event (source_team, event_type, received_at DESC);

COMMENT ON TABLE reporting.ingestion_failure IS
    'One row per record a reporting consumer could not ingest (DLT or exhausted retries), since V155.';
COMMENT ON COLUMN reporting.ingestion_failure.stage IS
    'ENVELOPE: the envelope could not be read; PAYLOAD: the payload was unusable; PROCESSING: it threw.';
COMMENT ON COLUMN reporting.ingestion_failure.detail IS
    'Safe diagnostic: exception class, field path, position or SQLState, cut to 500 characters. '
    'Never the payload nor a value taken from it.';
COMMENT ON COLUMN reporting.ingestion_failure.organization_id IS
    'Organization resolved for the record; null when it could not be resolved (platform only).';
COMMENT ON COLUMN reporting.ingestion_failure.dead_lettered IS
    'TRUE when the record went to the DLT and was counted in ingestion_counter.dead_lettered.';
COMMENT ON COLUMN reporting.ingestion_failure.attempts IS
    'Deliveries made before giving up: 1 for a rejection, the retry budget for a processing error.';
COMMENT ON COLUMN reporting.ingestion_failure.recovered_at IS
    'Instant the same event_id of the same team was processed afterwards; null while FAILED.';

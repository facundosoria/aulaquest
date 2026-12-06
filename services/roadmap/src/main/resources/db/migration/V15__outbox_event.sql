-- Transactional Outbox (T-01.12.5). D-T01125-01..08.
-- payload como TEXT y no JSONB porque H2 no mapea JSONB y los tests
-- validan el esquema con ddl-auto=validate (D-T01125-05).
CREATE TABLE outbox_event (
    id                UUID          PRIMARY KEY,
    event_id          UUID          NOT NULL,
    event_type        VARCHAR(64)   NOT NULL,
    aggregate_type    VARCHAR(64)   NOT NULL,
    aggregate_id      UUID          NOT NULL,
    course_cohort_id  UUID          NOT NULL,
    message_key       VARCHAR(64)   NOT NULL,
    payload           TEXT          NOT NULL,
    status            VARCHAR(16)   NOT NULL DEFAULT 'PENDING',
    attempts          INTEGER       NOT NULL DEFAULT 0,
    last_error        VARCHAR(1000),
    destination_topic VARCHAR(255),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at      TIMESTAMP WITH TIME ZONE,
    deleted_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_outbox_event_event_id UNIQUE (event_id),
    CONSTRAINT ck_outbox_event_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);
CREATE INDEX ix_outbox_event_pending ON outbox_event (status, created_at);

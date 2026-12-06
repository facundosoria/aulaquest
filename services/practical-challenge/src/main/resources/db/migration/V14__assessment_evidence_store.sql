-- Accepted telemetry batches and immutable evidence events (CON-202, EVS-001).
-- V12/V13 create pairing codes and sessions; this migration extends their session table.

ALTER TABLE assessment_sessions
    ADD COLUMN last_client_seq bigint NOT NULL DEFAULT 0 CHECK (last_client_seq >= 0),
    ADD COLUMN last_client_hash char(64) NOT NULL DEFAULT repeat('0', 64),
    ADD COLUMN last_server_hash char(64) NOT NULL DEFAULT repeat('0', 64);

CREATE TABLE assessment_batches (
    session_id uuid NOT NULL REFERENCES assessment_sessions(session_id),
    batch_id uuid NOT NULL,
    batch_hash char(64) NOT NULL,
    first_seq bigint NOT NULL CHECK (first_seq > 0),
    last_seq bigint NOT NULL CHECK (last_seq >= first_seq),
    tree_hash char(64),
    prev_receipt_hash char(64) NOT NULL,
    accepted_at timestamptz NOT NULL,
    server_hash char(64) NOT NULL,
    skew_ms bigint NOT NULL,
    receipt_verdicts jsonb NOT NULL DEFAULT '[]'::jsonb,
    receipt_session_state varchar(32) NOT NULL,
    heartbeat_interval_sec integer NOT NULL CHECK (heartbeat_interval_sec BETWEEN 15 AND 30),
    PRIMARY KEY (session_id, batch_id),
    UNIQUE (session_id, first_seq, last_seq)
);

CREATE TABLE assessment_events (
    event_id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES assessment_sessions(session_id),
    stream varchar(6) NOT NULL CHECK (stream IN ('CLIENT', 'SERVER')),
    seq bigint NOT NULL CHECK (seq > 0),
    client_ts timestamptz NOT NULL,
    server_ts timestamptz NOT NULL,
    event_type varchar(80) NOT NULL,
    type_version integer NOT NULL CHECK (type_version > 0),
    payload jsonb NOT NULL,
    payload_canonical text NOT NULL,
    payload_hash char(64) NOT NULL,
    prev_hash char(64) NOT NULL,
    event_hash char(64) NOT NULL,
    source varchar(30) NOT NULL,
    confidence varchar(20) NOT NULL CHECK (confidence IN ('ATTESTED', 'CLIENT_REPORTED')),
    batch_id uuid,
    UNIQUE (session_id, stream, seq),
    FOREIGN KEY (session_id, batch_id) REFERENCES assessment_batches(session_id, batch_id)
);

CREATE FUNCTION reject_assessment_evidence_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'assessment evidence is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER assessment_events_immutable
    BEFORE UPDATE OR DELETE ON assessment_events
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();

CREATE TRIGGER assessment_batches_immutable
    BEFORE UPDATE OR DELETE ON assessment_batches
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();

CREATE INDEX assessment_events_session_order_idx
    ON assessment_events (session_id, stream, seq);

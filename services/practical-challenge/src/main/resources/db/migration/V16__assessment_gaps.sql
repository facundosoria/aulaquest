-- Sequence and heartbeat gaps of an assessment session (ING-006, CON-108, TML-011).
-- A gap row records a detection fact and is never updated: its status is derived at read time
-- (UNEXPLAINED unless a RECOVERED reconciliation exists). Late data that tries to explain a gap
-- is recorded as a separate reconciliation row linked to the gap, so the original detection is
-- never erased. Both tables are append-only and reuse the V14 rejection function.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

CREATE TABLE assessment_gaps (
    gap_id uuid NOT NULL,
    session_id uuid NOT NULL REFERENCES assessment_sessions(session_id),
    kind varchar(16) NOT NULL CHECK (kind IN ('SEQ_GAP', 'HEARTBEAT_GAP')),
    from_seq bigint,
    to_seq bigint,
    from_at timestamptz,
    to_at timestamptz,
    cause varchar(32) NOT NULL,
    detected_at timestamptz NOT NULL,
    CONSTRAINT pk_assessment_gaps PRIMARY KEY (gap_id),
    CONSTRAINT ck_assessment_gaps_seq_range CHECK (kind <> 'SEQ_GAP'
        OR (from_seq IS NOT NULL AND to_seq IS NOT NULL AND from_seq > 0 AND to_seq >= from_seq)),
    CONSTRAINT ck_assessment_gaps_silence CHECK (kind <> 'HEARTBEAT_GAP'
        OR (from_at IS NOT NULL AND to_at IS NOT NULL AND to_at >= from_at))
);

-- The same missing range, or the same silence (identified by the last signal it started from),
-- is recorded only once per session, so repeated sweeps are idempotent.
CREATE UNIQUE INDEX uq_assessment_gaps_seq
    ON assessment_gaps (session_id, from_seq, to_seq) WHERE kind = 'SEQ_GAP';

CREATE UNIQUE INDEX uq_assessment_gaps_heartbeat
    ON assessment_gaps (session_id, from_at) WHERE kind = 'HEARTBEAT_GAP';

CREATE INDEX idx_assessment_gaps_session ON assessment_gaps (session_id, detected_at);

CREATE TABLE assessment_gap_reconciliations (
    reconciliation_id uuid NOT NULL,
    gap_id uuid NOT NULL REFERENCES assessment_gaps(gap_id),
    batch_id uuid NOT NULL,
    outcome varchar(20) NOT NULL CHECK (outcome IN ('RECOVERED', 'PARTIAL', 'REJECTED_ALTERED')),
    recovered_from_seq bigint,
    recovered_to_seq bigint,
    recorded_at timestamptz NOT NULL,
    CONSTRAINT pk_assessment_gap_reconciliations PRIMARY KEY (reconciliation_id),
    CONSTRAINT uq_assessment_gap_reconciliation_batch UNIQUE (gap_id, batch_id),
    CONSTRAINT ck_assessment_gap_reconciliation_range CHECK (
        (recovered_from_seq IS NULL AND recovered_to_seq IS NULL)
        OR (recovered_from_seq IS NOT NULL AND recovered_to_seq >= recovered_from_seq))
);

CREATE INDEX idx_assessment_gap_reconciliations_gap ON assessment_gap_reconciliations (gap_id);

CREATE TRIGGER assessment_gaps_immutable
    BEFORE UPDATE OR DELETE ON assessment_gaps
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();

CREATE TRIGGER assessment_gap_reconciliations_immutable
    BEFORE UPDATE OR DELETE ON assessment_gap_reconciliations
    FOR EACH ROW EXECUTE FUNCTION reject_assessment_evidence_mutation();

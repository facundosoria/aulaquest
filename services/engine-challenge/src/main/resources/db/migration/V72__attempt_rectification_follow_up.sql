-- Grade rectification follow-up (docs/plans/result-rectification.md, M1 to M5).

-- Contradictory receipts (an event ID or revision reused with other content) kept as evidence.
-- The original attempt_grade_revision row is never replaced.
CREATE TABLE attempt_grade_revision_conflict (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    source VARCHAR(32) NOT NULL,
    source_revision INTEGER NOT NULL,
    source_event_id UUID,
    source_audit_id VARCHAR(100),
    quality NUMERIC(6, 2),
    reason VARCHAR(64) NOT NULL,
    detected_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_attempt_grade_revision_conflict_attempt
    ON attempt_grade_revision_conflict (attempt_id, detected_at DESC);

-- Immutable result snapshot of each applied revision, held until the consumer contract exists.
-- Separate from outbox_event: the publisher takes every PENDING row there, and V9 allows a
-- single active Attempt row per attempt. The id is the identity the future event will carry.
CREATE TABLE attempt_result_propagation (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    grade_revision_id UUID NOT NULL REFERENCES attempt_grade_revision (id),
    result_revision INTEGER NOT NULL CHECK (result_revision >= 2),
    closure_event_id UUID REFERENCES outbox_event (id),
    event_type VARCHAR(64) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_attempt_result_propagation_revision UNIQUE (attempt_id, result_revision),
    CONSTRAINT uq_attempt_result_propagation_grade_revision UNIQUE (grade_revision_id)
);

CREATE INDEX idx_attempt_result_propagation_closure
    ON attempt_result_propagation (closure_event_id);

-- Durable cursor and lease of the completed-attempt rectification scan, one row per provider.
CREATE TABLE rectification_recovery_state (
    name VARCHAR(32) PRIMARY KEY,
    cursor_attempt_id UUID,
    lease_owner VARCHAR(100),
    lease_until TIMESTAMP WITH TIME ZONE
);

INSERT INTO rectification_recovery_state (name) VALUES ('THEORETICAL');

-- Per-attempt backoff after a failed snapshot read or application.
CREATE TABLE rectification_recovery_retry (
    attempt_id UUID PRIMARY KEY REFERENCES attempt (id),
    failures INTEGER NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_error VARCHAR(200)
);

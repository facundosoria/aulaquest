-- Verified Accounting life-outcome snapshots reconciled for attempts whose closure confirmations
-- predate life_delta/outcome_version. Accounting exposes no confirmation time, so reconciled_at is
-- the instant Motor verified and stored the snapshot.
CREATE TABLE attempt_life_outcome_reconciliation (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL,
    closure_event_id UUID NOT NULL,
    result_revision INTEGER NOT NULL,
    outcome_version INTEGER NOT NULL,
    correlation_id UUID NOT NULL,
    settlement_status VARCHAR(24) NOT NULL,
    reversed BOOLEAN NOT NULL,
    net_life_delta INTEGER NOT NULL,
    life_reason VARCHAR(64),
    reconciled_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_life_outcome_reconciliation_version UNIQUE (attempt_id, outcome_version),
    CONSTRAINT ck_life_outcome_reconciliation_version CHECK (outcome_version >= 1),
    CONSTRAINT ck_life_outcome_reconciliation_revision CHECK (result_revision >= 1)
);

CREATE INDEX idx_life_outcome_reconciliation_attempt
    ON attempt_life_outcome_reconciliation (attempt_id, result_revision);

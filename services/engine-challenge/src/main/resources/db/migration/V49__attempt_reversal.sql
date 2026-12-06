-- Reversal of an attempt whose closure Accounting already settled (issue #303).
-- A professor writes a reason and Motor republishes the original CHALLENGE_COMPLETED
-- payload as CHALLENGE_REVERSED; Accounting answers on accounting.events with
-- LIQUIDATION_REVERSED or LIQUIDATION_REVERSAL_REJECTED, correlating through
-- correlation_id = event_id of the reversal event.
-- event_id is the CHALLENGE_REVERSED outbox event and closure_event_id the closure
-- being reversed, so both outbox rows stay referenced the way an Accounting
-- confirmation keeps its closure row.
-- status only moves PENDING -> APPLIED or PENDING -> REJECTED: a rejected reversal
-- may be requested again while a pending or applied one may not, because an attempt
-- reverts at most once.
CREATE TABLE attempt_reversal (
    event_id UUID PRIMARY KEY,
    closure_event_id UUID NOT NULL REFERENCES outbox_event (id),
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    reason VARCHAR(512) NOT NULL,
    requested_by UUID NOT NULL,
    requested_by_role VARCHAR(32) NOT NULL,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(16) NOT NULL,
    rejection_reason VARCHAR(64),
    response_event_id UUID,
    resolved_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_attempt_reversal_status
        CHECK (status IN ('PENDING', 'APPLIED', 'REJECTED'))
);

CREATE UNIQUE INDEX uq_attempt_reversal_open
    ON attempt_reversal (attempt_id) WHERE status <> 'REJECTED';

CREATE INDEX idx_attempt_reversal_attempt
    ON attempt_reversal (attempt_id, requested_at DESC);

CREATE INDEX idx_attempt_reversal_closure
    ON attempt_reversal (closure_event_id);

-- Publication of CHALLENGE_RESULT_RECTIFIED and Accounting's answers (contract Accounting-Motor v0.1,
-- sections 5, 6 and 8), and the reason a grade revision was left in CONFLICT (G05 contract v0.2, P2).

-- event_id: identity of the current publication; stable across technical retries, new after a rejection.
-- outcome_*: last Accounting answer, LIQUIDATION_ADJUSTED or LIQUIDATION_ADJUSTMENT_REJECTED.
ALTER TABLE attempt_result_propagation
    ADD COLUMN event_id UUID,
    ADD COLUMN released_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN outcome_event_id UUID,
    ADD COLUMN outcome_reason VARCHAR(64),
    ADD COLUMN coins_delta NUMERIC(12, 2),
    ADD COLUMN coins_total NUMERIC(12, 2),
    ADD COLUMN resolved_at TIMESTAMP WITH TIME ZONE;

CREATE UNIQUE INDEX uq_attempt_result_propagation_event
    ON attempt_result_propagation (event_id);

CREATE INDEX idx_attempt_result_propagation_status
    ON attempt_result_propagation (status, created_at);

ALTER TABLE attempt_grade_revision
    ADD COLUMN conflict_reason VARCHAR(64);

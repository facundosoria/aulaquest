-- An evaluation request owns one attempt, irrespective of its delivery state.
-- Existing duplicates require operator reconciliation; never delete their evidence automatically.
CREATE UNIQUE INDEX uq_llm_outbox_attempt_closed
    ON llm_event_outbox (aggregate_id) WHERE event_type = 'ATTEMPT_CLOSED';

CREATE INDEX idx_attempt_closed_recovery
    ON attempts (attempt_id) WHERE submission_datetime IS NOT NULL;

-- Keep Accounting positive settlements separate from the academic attempt state.
-- The Accounting event id deduplicates redeliveries; the closure event id links
-- the confirmation back to the exact Motor event that Accounting applied.
-- Mirrors V29 (attempt_liquidation_rejection) without a reason: LIQUIDATION_APPLIED
-- carries no reason nor invalid fields (tpi-accounting#151).
CREATE TABLE attempt_liquidation_confirmation (
    event_id UUID PRIMARY KEY,
    closure_event_id UUID NOT NULL REFERENCES outbox_event (id),
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    received_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_attempt_liquidation_confirmation_attempt
    ON attempt_liquidation_confirmation (attempt_id, received_at DESC);

CREATE INDEX idx_attempt_liquidation_confirmation_closure
    ON attempt_liquidation_confirmation (closure_event_id);

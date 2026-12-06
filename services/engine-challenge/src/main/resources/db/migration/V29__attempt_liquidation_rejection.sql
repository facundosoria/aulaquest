-- Keep Accounting settlement failures separate from the academic attempt state.
-- The Accounting event id deduplicates redeliveries; the closure event id links
-- the rejection back to the exact Motor event that Accounting declined.
CREATE TABLE attempt_liquidation_rejection (
    event_id UUID PRIMARY KEY,
    closure_event_id UUID NOT NULL REFERENCES outbox_event (id),
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    reason VARCHAR(64) NOT NULL,
    invalid_fields TEXT,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_attempt_liquidation_rejection_attempt
    ON attempt_liquidation_rejection (attempt_id, received_at DESC);

CREATE INDEX idx_attempt_liquidation_rejection_closure
    ON attempt_liquidation_rejection (closure_event_id);

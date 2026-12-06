-- Deduplicate practical delivery and correction events in the same transaction as their effects.
CREATE TABLE practical_attempt_event_receipt (
    event_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    event_type VARCHAR(40) NOT NULL,
    processed BOOLEAN NOT NULL DEFAULT TRUE,
    correction_status VARCHAR(30),
    quality NUMERIC(5,2)
);

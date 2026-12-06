-- Life holds Accounting released without settling the attempt, kept apart from the academic
-- state. The Accounting event id deduplicates redeliveries; the reason stays opaque text so a
-- reason Accounting adds later reaches Motor without a release. An attempt can hold more than
-- one release over its life (one per reservation generation), so the event id is the key.
CREATE TABLE attempt_life_hold_release (
    event_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    life_hold_id VARCHAR(36) NOT NULL,
    release_reason VARCHAR(64) NOT NULL,
    released_at TIMESTAMP WITH TIME ZONE NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_attempt_life_hold_release_attempt
    ON attempt_life_hold_release (attempt_id, received_at DESC);

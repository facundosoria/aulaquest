-- US-01 T12: Idempotency-Key for the PUT parameters endpoint.
-- Stores the already generated response so that replaying the same key
-- (same Idempotency-Key header) returns the previous result without
-- creating another parameter version. TTL of 24h: past that time the key
-- is considered expired and can be reused (it gets overwritten).

CREATE SCHEMA IF NOT EXISTS administration;

CREATE TABLE IF NOT EXISTS administration.idempotency_key (
    id             VARCHAR(200) PRIMARY KEY,
    param_key      VARCHAR(50)   NOT NULL,
    response_body  TEXT          NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_idempotency_key_created_at
    ON administration.idempotency_key (created_at);

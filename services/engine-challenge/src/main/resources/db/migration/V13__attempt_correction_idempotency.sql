-- Correlate correction submissions and callbacks with one stable key per attempt.
ALTER TABLE attempt ADD COLUMN correction_idempotency_key VARCHAR(36);

UPDATE attempt
SET correction_idempotency_key = CAST(id AS VARCHAR(36));

ALTER TABLE attempt ALTER COLUMN correction_idempotency_key SET NOT NULL;
ALTER TABLE attempt ADD CONSTRAINT uq_attempt_correction_idempotency_key
    UNIQUE (correction_idempotency_key);

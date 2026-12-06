-- US-9477 T02 (Taiga #9552): Add pending_closes_at and pending_closes_at_requested_at to goal table.
BEGIN;
ALTER TABLE goal ADD COLUMN IF NOT EXISTS pending_closes_at TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE goal ADD COLUMN IF NOT EXISTS pending_closes_at_requested_at TIMESTAMP WITHOUT TIME ZONE;
COMMIT;

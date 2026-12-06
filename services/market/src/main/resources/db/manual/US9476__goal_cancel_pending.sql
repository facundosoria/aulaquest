-- US-9476 T03 (Taiga #9549): Add cancel_pending flag to goal table.
-- Flags collective goals whose course cohort was archived while settling or forfeiting (D24).
--
-- Why: when a course cohort is archived, any goal currently in SETTLING or
-- FORFEITING has an in-flight collective purchase charge with Accounting.
-- Accounting rejects that charge (e.g. HOLD_SET_MISMATCH) because holds were
-- released via ACCOUNT_DEACTIVATED. Upon receiving the charge rejection, a goal
-- with cancel_pending=true transitions to CANCELLED instead of retrying or reopening.
--
-- How to apply:
--   psql -h <host> -p 5432 -U <user> -d <db> -f db/manual/US9476__goal_cancel_pending.sql

BEGIN;

ALTER TABLE goal
    ADD COLUMN IF NOT EXISTS cancel_pending BOOLEAN NOT NULL DEFAULT FALSE;

COMMIT;

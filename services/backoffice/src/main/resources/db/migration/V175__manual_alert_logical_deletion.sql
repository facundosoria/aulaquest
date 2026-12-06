-- =========================================================================
-- V175: logical removal of manual alerts (fix of 2026-11-06).
-- An ADMIN can take a manual alert out of the Backoffice lists and counters. The record stays,
-- with its notices and its idempotency key: the notices already sent are never retracted, and a
-- retry of the same request still replays the stored alert instead of sending it again.
-- =========================================================================

ALTER TABLE reporting.manual_alert ADD COLUMN deleted_at TIMESTAMPTZ;

COMMENT ON COLUMN reporting.manual_alert.deleted_at IS
    'Logical removal timestamp: the alert leaves the lists; its notices and idempotency key stay.';

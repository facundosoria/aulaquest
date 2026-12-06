-- MEMBERSHIP_NO_LONGER_VALID is an OrderCancellationReason (the confirmation guard rolls an order back
-- with it) but no earlier migration let the column hold it, so the rollback failed on the check and the
-- order stayed in ITEM_PROVISIONED. Widen orders_cancellation_reason_check to the whole enum.
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_cancellation_reason_check;

ALTER TABLE orders ADD CONSTRAINT orders_cancellation_reason_check
    CHECK (cancellation_reason IN ('ITEM_PROVISION_FAILED', 'HOLD_NOT_SETTLED',
                                   'CONFIRMATION_DEADLINE_EXCEEDED', 'ITEM_CREDIT_FAILED',
                                   'CANCELLED_BY_STUDENT', 'MEMBERSHIP_NO_LONGER_VALID'));

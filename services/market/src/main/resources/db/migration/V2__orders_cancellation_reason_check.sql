-- US-9733: widen orders_cancellation_reason_check to include CANCELLED_BY_STUDENT.
-- Required so orders cancelled in progress by students can persist with their specific reason.
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_cancellation_reason_check;

ALTER TABLE orders ADD CONSTRAINT orders_cancellation_reason_check
    CHECK (cancellation_reason IN ('ITEM_PROVISION_FAILED', 'HOLD_NOT_SETTLED',
                                   'CONFIRMATION_DEADLINE_EXCEEDED', 'ITEM_CREDIT_FAILED',
                                   'CANCELLED_BY_STUDENT'));

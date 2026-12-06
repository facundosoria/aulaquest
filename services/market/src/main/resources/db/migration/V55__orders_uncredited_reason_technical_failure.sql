-- tpi-market#427: Accounting answers LIFE_PURCHASE_REJECTED with TECHNICAL_FAILURE when it runs out of retries.
-- Mercado resends LIFE_PURCHASE_CONFIRMED and stores the reason on the order only once its resends are exhausted,
-- so the column must accept it. Widen orders_uncredited_reason_check to the whole LifeCreditRejectionReason enum.
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_uncredited_reason_check;

ALTER TABLE orders ADD CONSTRAINT orders_uncredited_reason_check
    CHECK (uncredited_reason IN ('ACCOUNT_NOT_FOUND', 'ACCOUNT_INACTIVE', 'TECHNICAL_FAILURE', 'UNRECOGNIZED'));

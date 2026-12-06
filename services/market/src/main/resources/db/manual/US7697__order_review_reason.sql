-- US-7697 T04/T05/T08: run before deploying the nullable review mark.
-- Existing rows stay unmarked; no purchase state or stock is changed.
BEGIN;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS review_reason VARCHAR(30);
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_review_reason_check;
ALTER TABLE orders ADD CONSTRAINT orders_review_reason_check
    CHECK (review_reason IN ('HOLD_VERIFICATION_UNRESOLVED', 'REVOKE_IDENTITY_UNRESOLVED', 'LIFE_CREDIT_SHORTFALL', 'ITEM_REVOKE_FAILED'));
COMMIT;

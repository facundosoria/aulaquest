-- Preserve when Market observed a direct-purchase hold grant so the
-- confirmation margin is based on the hold lifetime, not order age.
ALTER TABLE orders
    ADD COLUMN hold_granted_at TIMESTAMP(6) WITHOUT TIME ZONE;

-- Existing active purchases may still be waiting on this deadline. Their
-- latest status timestamp is a conservative lower bound for the hold lifetime.
UPDATE orders
SET hold_granted_at = updated_at
WHERE hold_expires_at IS NOT NULL
  AND status IN ('HOLD_GRANTED', 'ITEM_PROVISION_REQUESTED', 'ITEM_PROVISIONED');

-- tpi-market AI credits QA (2026-11-22): a purchase of an AI credits offer whose LLM pool is exhausted rejects the
-- order with AI_CREDITS_UNAVAILABLE, but the check never listed it. Postgres refused the update, the transaction rolled
-- back, the order stayed CREATED and the purchase answered 5xx. Widen orders_rejection_reason_check to the whole
-- OrderRejectionReason enum.
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_rejection_reason_check;

ALTER TABLE orders ADD CONSTRAINT orders_rejection_reason_check
    CHECK (rejection_reason IN ('LIFE_CAP_REACHED', 'INSUFFICIENT_FUNDS', 'ACCOUNT_NOT_FOUND',
                                'ACCOUNT_INACTIVE', 'HOLD_ALREADY_EXISTS', 'HOLD_NOT_FOUND',
                                'INVALID_HOLD_STATE', 'INVALID_AMOUNT', 'INVALID_ORDER_TYPE',
                                'INVALID_TTL', 'MALFORMED_COMMAND', 'PROVISION_FAILED',
                                'AI_CREDITS_UNAVAILABLE'));

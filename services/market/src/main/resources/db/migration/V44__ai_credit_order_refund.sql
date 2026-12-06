-- tpi-market#375: refund of a charged AI credit order that LLM closed without delivery
-- (PURCHASE_REFUND_REQUESTED to Accounting, tpi-accounting#467), and the separate wait of a
-- delivery_blocked order (tpi-accounting#435). Every column is nullable: existing rows were never
-- refund candidates, and AI credits are off in production, so nothing is backfilled.

ALTER TABLE ai_credit_orders
    -- What Accounting charged: the hold's order_id (order_ref, auction id or re-entry id) and the debit.
    ADD COLUMN hold_order_id VARCHAR(36),
    ADD COLUMN charged_amount NUMERIC(19, 2),
    -- First delivery_blocked answer; the window is counted from here.
    ADD COLUMN delivery_blocked_since TIMESTAMP(6) WITHOUT TIME ZONE,
    -- Refund lifecycle.
    ADD COLUMN refund_status VARCHAR(40),
    ADD COLUMN refund_event_id UUID,
    ADD COLUMN refund_requested_at TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN refund_resolved_at TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN refund_rejection_reason VARCHAR(64),
    ADD COLUMN refund_reversal_entry_id VARCHAR(36),
    ADD COLUMN refund_original_entry_id VARCHAR(36),
    -- Evidence of LLM's definitive closure without delivery (tpi-llm#434), kept before requesting.
    ADD COLUMN llm_order_status VARCHAR(64),
    ADD COLUMN llm_closed_at TIMESTAMP(6) WITHOUT TIME ZONE;

ALTER TABLE ai_credit_orders
    ADD CONSTRAINT chk_ai_credit_orders_refund_status CHECK (refund_status IS NULL OR refund_status IN (
        'CLOSURE_REQUIRED', 'REQUESTED', 'REFUNDED', 'REJECTED'
    )),
    ADD CONSTRAINT chk_ai_credit_orders_charged_amount CHECK (charged_amount IS NULL OR charged_amount > 0),
    ADD CONSTRAINT uk_ai_credit_orders_refund_event_id UNIQUE (refund_event_id);

-- The job resends unanswered refund requests.
CREATE INDEX idx_ai_credit_order_refund_retry ON ai_credit_orders (refund_status, refund_requested_at);

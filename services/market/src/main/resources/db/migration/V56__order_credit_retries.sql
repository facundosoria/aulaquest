-- tpi-market#427: resends of LIFE_PURCHASE_CONFIRMED and ITEM_CONFIRMED after Accounting answers TECHNICAL_FAILURE.
-- One row per order; next_resend_at is set only while a resend is due, so the job reads a small partial index.
CREATE TABLE order_credit_retries (
    order_id        BIGINT                         NOT NULL PRIMARY KEY,
    organization_id UUID                           NOT NULL,
    kind            VARCHAR(10)                    NOT NULL,
    resends         INTEGER                        NOT NULL,
    next_resend_at  TIMESTAMP(6) WITHOUT TIME ZONE,
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    version         BIGINT                         NOT NULL DEFAULT 0,
    -- Referenced by (id, organization_id), as every child of an order (V31): a row never points outside its organization.
    CONSTRAINT fk_order_credit_retries_order
        FOREIGN KEY (order_id, organization_id) REFERENCES orders (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT chk_order_credit_retries_kind CHECK (kind IN ('LIFE', 'ITEM')),
    CONSTRAINT chk_order_credit_retries_resends CHECK (resends >= 0)
);

CREATE INDEX idx_order_credit_retries_due
    ON order_credit_retries (next_resend_at, order_id)
    WHERE next_resend_at IS NOT NULL;

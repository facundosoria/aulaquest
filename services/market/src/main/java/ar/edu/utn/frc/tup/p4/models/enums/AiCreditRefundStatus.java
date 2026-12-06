package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Refund state of a charged AI credit order that LLM never delivered
 * (tpi-market#375). An order without a refund state was never a refund
 * candidate.
 */
public enum AiCreditRefundStatus {

    /**
     * Mercado gave up delivering (definitive LLM error, or the
     * {@code delivery_blocked} window ran out): the coins can only be
     * refunded after LLM closes the order without delivery (tpi-llm#434).
     */
    CLOSURE_REQUIRED,

    /** {@code PURCHASE_REFUND_REQUESTED} was written; waiting for Accounting. */
    REQUESTED,

    /** Accounting answered {@code PURCHASE_REFUNDED}: the coins are back. Terminal. */
    REFUNDED,

    /**
     * Accounting answered {@code PURCHASE_REFUND_REJECTED}: nothing was
     * written. Every reason is definitive, so the order is left for manual
     * review; an operator may request it again once the cause is fixed.
     */
    REJECTED
}

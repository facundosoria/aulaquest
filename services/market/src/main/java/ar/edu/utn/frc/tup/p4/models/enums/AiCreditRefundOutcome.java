package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * What {@code AiCreditRefundService.requestRefund} did (tpi-market#375).
 */
public enum AiCreditRefundOutcome {

    /** {@code PURCHASE_REFUND_REQUESTED} was written with a new {@code event_id}. */
    REQUESTED,

    /** A request is already waiting for Accounting; nothing new was written. */
    ALREADY_REQUESTED,

    /** The coins were already refunded; nothing was written. */
    ALREADY_REFUNDED,

    /** {@code market.ai-credits.refund.enabled} is off; nothing was written. */
    DISABLED,

    /** No AI credit order has that id; nothing was written. */
    NOT_FOUND,

    /** The credits were delivered, so there is nothing to give back. */
    DELIVERED,

    /**
     * Mercado does not know what Accounting charged (hold, its
     * {@code order_id} or the debit), or the data would be rejected; the
     * order is left for manual review.
     */
    MISSING_CHARGE
}

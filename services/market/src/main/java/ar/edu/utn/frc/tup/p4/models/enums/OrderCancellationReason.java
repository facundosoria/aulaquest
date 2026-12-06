package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Persisted discriminator of why an order ended at {@link OrderStatus#CANCELLED}
 * (US-138 T05, D7). {@code CANCELLED} alone can no longer tell the student
 * what happened: two opposite causes now reach it, and only this enum tells
 * them apart.
 */
public enum OrderCancellationReason {

    /**
     * The item was never delivered; Inventario failed or timed out, and the
     * Banco hold was released back to the student's balance.
     * @deprecated retained for historical rows; new item purchases use
     *     {@link #CONFIRMATION_DEADLINE_EXCEEDED}
     */
    @Deprecated
    ITEM_PROVISION_FAILED,

    /**
     * The item was delivered, but Banco's hold was released or expired
     * before the debit could be confirmed, so nothing was charged (D6).
     */
    HOLD_NOT_SETTLED,

    /**
     * The purchase was not confirmed before {@code holdExpiresAt - margin};
     * the Banco hold was released and the reserved stock freed (US-7697 T03).
     */
    CONFIRMATION_DEADLINE_EXCEEDED,

    /**
     * Accounting failed to credit the item; the Banco hold was released and
     * reserved stock freed, with no item revocation (US-7697 T05).
     */
    ITEM_CREDIT_FAILED,

    /**
     * The purchasing student voluntarily cancelled the purchase while it was
     * in progress (US-9733).
     */
    CANCELLED_BY_STUDENT,

    /**
     * The membership or enrollment that authorized the purchase stopped being
     * valid (cohort no longer {@code ACTIVE}, or the student no longer
     * {@code VALIDATED}/eligible) when it was revalidated before completing
     * the saga (US-8403, DEC-021). The hold was released and the reserved
     * stock freed, so nothing was charged.
     */
    MEMBERSHIP_NO_LONGER_VALID
}

package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Optional;

/**
 * Normalized reason carried by {@code PURCHASE_FAILED} (US-1051, purchase
 * notice contract version 1). Notificaciones only sees these six values,
 * never Accounting's own codes, so the notice does not tie it to the
 * Accounting contract.
 */
public enum PurchaseFailureReason {

    /**
     * The student did not have enough coins.
     */
    INSUFFICIENT_FUNDS,

    /**
     * The student's account in the course does not exist or is inactive.
     */
    ACCOUNT_UNAVAILABLE,

    /**
     * The student already holds the maximum number of lives allowed.
     */
    LIFE_CAP_REACHED,

    /**
     * The purchase took too long and the coin reservation expired.
     */
    RESERVATION_EXPIRED,

    /**
     * The item could not be delivered; the reserved coins were released.
     */
    ITEM_DELIVERY_FAILED,

    /**
     * Technical error while processing the purchase.
     */
    PROCESSING_ERROR;

    /**
     * Resolves the notice reason for an order's final state, following the
     * contract's table: rejections by their recorded cause, expiry, and a
     * failed delivery. A purchase cancelled because it missed its
     * confirmation deadline ({@code CONFIRMATION_DEADLINE_EXCEEDED},
     * US-7697 T03) is reported as {@link #RESERVATION_EXPIRED}. Any other
     * state, including a delivered item left
     * unpaid ({@code CANCELLED(HOLD_NOT_SETTLED)}, Q-019), has no failure
     * notice.
     *
     * @param status the order's current status
     * @param rejectionReason the recorded rejection cause, if any
     * @param cancellationReason the recorded cancellation cause, if any
     * @return the notice reason, or empty when no failure notice applies
     */
    public static Optional<PurchaseFailureReason> of(OrderStatus status,
            OrderRejectionReason rejectionReason, OrderCancellationReason cancellationReason) {
        if (status == null) {
            return Optional.empty();
        }
        return switch (status) {
            case REJECTED_INSUFFICIENT_FUNDS -> Optional.of(INSUFFICIENT_FUNDS);
            case REJECTED -> Optional.of(fromRejection(rejectionReason));
            case EXPIRED -> Optional.of(RESERVATION_EXPIRED);
            case CANCELLED -> fromCancellation(cancellationReason);
            default -> Optional.empty();
        };
    }

    /**
     * Maps a recorded cancellation cause to its notice reason; a
     * {@code null} cause (a legacy row) is a failed delivery.
     *
     * @param cancellationReason the recorded cancellation cause, possibly null
     * @return the notice reason, or empty when no failure notice applies
     */
    private static Optional<PurchaseFailureReason> fromCancellation(
            OrderCancellationReason cancellationReason) {
        if (cancellationReason == null) {
            return Optional.of(ITEM_DELIVERY_FAILED);
        }
        return switch (cancellationReason) {
            case HOLD_NOT_SETTLED, CANCELLED_BY_STUDENT -> Optional.empty();
            case CONFIRMATION_DEADLINE_EXCEEDED -> Optional.of(RESERVATION_EXPIRED);
            case ITEM_PROVISION_FAILED, ITEM_CREDIT_FAILED, MEMBERSHIP_NO_LONGER_VALID ->
                    Optional.of(ITEM_DELIVERY_FAILED);
        };
    }

    /**
     * Maps a recorded Accounting rejection cause to its notice reason;
     * causes with no notice reason of their own become
     * {@link #PROCESSING_ERROR}.
     *
     * @param rejectionReason the recorded rejection cause, possibly null
     * @return the notice reason
     */
    private static PurchaseFailureReason fromRejection(OrderRejectionReason rejectionReason) {
        if (rejectionReason == null) {
            return PROCESSING_ERROR;
        }
        return switch (rejectionReason) {
            case INSUFFICIENT_FUNDS -> INSUFFICIENT_FUNDS;
            case ACCOUNT_NOT_FOUND, ACCOUNT_INACTIVE -> ACCOUNT_UNAVAILABLE;
            case LIFE_CAP_REACHED -> LIFE_CAP_REACHED;
            default -> PROCESSING_ERROR;
        };
    }
}

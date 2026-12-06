package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Locale;

/**
 * Why Accounting could not credit an item, as sent in
 * {@code ITEM_CREDIT_FAILED.reason}: the values of its AsyncAPI
 * {@code ItemCreditFailureReason} plus {@link #UNRECOGNIZED} for anything
 * else. Only {@link #TECHNICAL_FAILURE} is retryable (tpi-market#427); every
 * other value is a final business answer.
 */
public enum ItemCreditFailureReason {

    /** No account for the event's student and course. */
    ACCOUNT_NOT_FOUND,

    /** The account is not active. */
    ACCOUNT_INACTIVE,

    /** The inventory cannot store the item as sent. */
    INVALID_ITEM,

    /** The item mode is not supported by Accounting. */
    UNSUPPORTED_ITEM_MODE,

    /** Mercado already revoked the order. */
    ORDER_REVOKED,

    /** The order was already credited with another catalog item (tpi-accounting#521). */
    ORDER_ITEM_MISMATCH,

    /**
     * Accounting ran out of retries for a technical reason and credited
     * nothing; a resend may succeed (tpi-market#427).
     */
    TECHNICAL_FAILURE,

    /** A null, blank or unknown wire value: treated as final. */
    UNRECOGNIZED;

    /**
     * Tolerant reader of the wire value.
     *
     * @param wireCode raw {@code reason}, may be null
     * @return the matching constant, or {@link #UNRECOGNIZED}
     */
    public static ItemCreditFailureReason fromWireCode(String wireCode) {
        if (wireCode == null || wireCode.isBlank()) {
            return UNRECOGNIZED;
        }
        String normalized = wireCode.trim().toUpperCase(Locale.ROOT);
        for (ItemCreditFailureReason reason : values()) {
            if (reason != UNRECOGNIZED && reason.name().equals(normalized)) {
                return reason;
            }
        }
        return UNRECOGNIZED;
    }

    /**
     * Tells whether a resend can fix the failure.
     *
     * @return {@code true} only for {@link #TECHNICAL_FAILURE}
     */
    public boolean isRetryable() {
        return this == TECHNICAL_FAILURE;
    }
}

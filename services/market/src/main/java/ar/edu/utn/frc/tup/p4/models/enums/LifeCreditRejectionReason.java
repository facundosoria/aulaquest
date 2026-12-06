package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Locale;

/**
 * Why Accounting refused to credit the lives of a charged purchase, as sent
 * in {@code LIFE_PURCHASE_REJECTED.reason} (US-6268 T04): the account
 * reasons Accounting already uses in {@code HOLD_REJECTED}, plus the
 * transient {@link #TECHNICAL_FAILURE} (tpi-market#427).
 */
public enum LifeCreditRejectionReason {

    /**
     * No account for the event's {@code studentId} and {@code courseId}: a
     * data error, the event does not match the hold.
     */
    ACCOUNT_NOT_FOUND,

    /**
     * The account was deactivated between the hold confirmation and the
     * processing of the event.
     */
    ACCOUNT_INACTIVE,

    /**
     * Accounting ran out of retries for a technical reason (tpi-market#427)
     * and credited nothing. Transient: Mercado resends
     * {@code LIFE_PURCHASE_CONFIRMED} and only stores this reason on the
     * order once its resends are exhausted.
     */
    TECHNICAL_FAILURE,

    /**
     * Fallback for a null, blank or unknown wire value. The order is still
     * marked, since coins were debited and no lives were credited.
     */
    UNRECOGNIZED;

    /**
     * Tolerant reader of the wire value.
     *
     * @param wireCode raw {@code reason}, may be null
     * @return the matching constant, or {@link #UNRECOGNIZED}
     */
    public static LifeCreditRejectionReason fromWireCode(String wireCode) {
        if (wireCode == null || wireCode.isBlank()) {
            return UNRECOGNIZED;
        }
        String normalized = wireCode.trim().toUpperCase(Locale.ROOT);
        for (LifeCreditRejectionReason reason : values()) {
            if (reason != UNRECOGNIZED && reason.name().equals(normalized)) {
                return reason;
            }
        }
        return UNRECOGNIZED;
    }

    /**
     * Tells whether a resend can fix the rejection.
     *
     * @return {@code true} only for {@link #TECHNICAL_FAILURE}
     */
    public boolean isRetryable() {
        return this == TECHNICAL_FAILURE;
    }
}

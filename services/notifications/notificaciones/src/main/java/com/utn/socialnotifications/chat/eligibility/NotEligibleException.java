package com.utn.socialnotifications.chat.eligibility;

/**
 * The two students do not share an active cohort.
 */
public final class NotEligibleException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Reason code returned to the client. */
    public static final String REASON = "NOT_ELIGIBLE";

    /**
     * Creates the refusal.
     */
    public NotEligibleException() {
        super(REASON);
    }
}

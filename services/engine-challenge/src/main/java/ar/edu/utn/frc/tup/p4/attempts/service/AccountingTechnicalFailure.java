package ar.edu.utn.frc.tup.p4.attempts.service;

/**
 * Resend policy for an Accounting answer that reports a technical failure.
 * Accounting sends it after its retries fail and the change is rolled back,
 * so Motor can send the same request again a bounded number of times.
 */
public final class AccountingTechnicalFailure {
    /** Reason Accounting publishes after rolling back the whole change. */
    public static final String REASON = "TECHNICAL_FAILURE";
    /** Automatic resends of one request before an operator takes over. */
    public static final int MAX_RESENDS = 3;
    /** Wait before the first resend; each later resend doubles it. */
    public static final long FIRST_DELAY_SECONDS = 60L;

    private AccountingTechnicalFailure() {
        // Static policy only.
    }

    /**
     * Tells whether an Accounting reason reports a technical failure.
     *
     * @param reason Accounting rejection reason
     * @return true for {@value #REASON}
     */
    public static boolean isTechnicalFailure(String reason) {
        return REASON.equals(reason);
    }

    /**
     * Tells whether one more resend is still allowed.
     *
     * @param resend 1-based number of the resend being considered
     * @return true while it does not exceed {@value #MAX_RESENDS}
     */
    public static boolean allows(int resend) {
        return resend <= MAX_RESENDS;
    }

    /**
     * Wait before a resend: one minute, then two, then four.
     *
     * @param resend 1-based number of an allowed resend
     * @return seconds to wait before publishing it
     */
    public static long delaySeconds(int resend) {
        return FIRST_DELAY_SECONDS << Math.max(0, resend - 1);
    }
}

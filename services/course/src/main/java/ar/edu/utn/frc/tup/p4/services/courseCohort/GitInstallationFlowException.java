package ar.edu.utn.frc.tup.p4.services.courseCohort;

/**
 * Controlled failure of a cohort GitHub App installation flow.
 */
public final class GitInstallationFlowException extends RuntimeException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Reason the installation flow could not be used.
     */
    public enum Reason {

        /** State is malformed or was never issued. */
        UNKNOWN_STATE,

        /** State is older than its configured lifetime. */
        EXPIRED,

        /** State was already consumed by a previous callback. */
        ALREADY_CONSUMED,

        /** State was cancelled by its actor. */
        CANCELLED,

        /** Actor does not own the flow. */
        ACTOR_MISMATCH,

        /** Callback does not carry a usable installation identifier. */
        INVALID_INSTALLATION,

        /** The cohort already has an unexpired pending flow. */
        PENDING_FLOW_EXISTS
    }

    /** Controlled reason of the failure. */
    private final Reason reason;

    /**
     * Creates the exception with a controlled reason.
     *
     * @param paramReason controlled failure reason
     * @param message human-readable detail
     */
    public GitInstallationFlowException(Reason paramReason, String message) {
        super(message);
        this.reason = paramReason;
    }

    /**
     * Creates the exception with a controlled reason and preserves the
     * internal cause for diagnostics without exposing it to callers.
     *
     * @param paramReason controlled failure reason
     * @param message human-readable detail
     * @param cause internal cause, never returned to the caller
     */
    public GitInstallationFlowException(Reason paramReason, String message, Throwable cause) {
        super(message, cause);
        this.reason = paramReason;
    }

    /**
     * Gets the controlled failure reason.
     *
     * @return failure reason
     */
    public Reason getReason() {
        return reason;
    }
}

package ar.edu.utn.frc.tup.p4.authoring.domain;

/**
 * Lifecycle of a professor's durable authoring operation. The active states are
 * counted against the configured limits; the terminal ones are never dispatched
 * or polled again.
 */
public enum AuthoringOperationStatus {

    /** Persisted locally, not yet accepted by the LLM service. */
    PENDING_DISPATCH,

    /** Accepted by the LLM service and waiting for the generation to start. */
    ACCEPTED,

    /** The LLM service is generating the change set. */
    GENERATING,

    /** Validated change set available for review. */
    READY,

    /** The operation failed with a safe error code. */
    FAILED,

    /** The operation passed its expiry before reaching a proposal. */
    EXPIRED,

    /** The professor or a limit cancelled the operation. */
    CANCELLED;

    /**
     * Counts as active for the per-challenge limit.
     * @return true for PENDING_DISPATCH, ACCEPTED and GENERATING
     */
    public boolean isActive() {
        return this == PENDING_DISPATCH || this == ACCEPTED || this == GENERATING;
    }

    /**
     * Tells whether the operation reached a final state.
     * @return {@code true} for READY, FAILED, EXPIRED and CANCELLED
     */
    public boolean isTerminal() {
        return this == READY || this == FAILED || this == EXPIRED || this == CANCELLED;
    }
}

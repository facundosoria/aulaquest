package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Progress of one auction settlement step (US #8397, Task #12132). Only
 * {@link #CONFIRMED} resolves a step, and it is terminal: a rejection or a
 * missing answer never counts as a confirmation.
 */
public enum AuctionSettlementStepStatus {

    /** Registered, no command sent yet. */
    PENDING,

    /** A command was sent and its answer has not arrived. */
    IN_FLIGHT,

    /** The positive answer arrived; terminal. */
    CONFIRMED,

    /** The last answer was a rejection or the attempt failed; retryable. */
    FAILED
}

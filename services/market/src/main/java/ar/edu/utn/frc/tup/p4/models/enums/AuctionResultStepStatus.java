package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Public status of one settlement step (US-8397 / Task-11468): charge,
 * delivery or release. It hides the retry bookkeeping of the internal step.
 */
public enum AuctionResultStepStatus {

    /** Not started, or waiting for the next attempt. */
    PENDING,

    /** A command was sent and its answer is awaited. */
    IN_PROGRESS,

    /** The last attempt failed. */
    FAILED,

    /** The step is done. */
    CONFIRMED;

    /**
     * Maps the internal step status to the public one.
     *
     * @param status internal status of the settlement step
     * @return the public status
     */
    public static AuctionResultStepStatus from(AuctionSettlementStepStatus status) {
        return switch (status) {
            case PENDING -> PENDING;
            case IN_FLIGHT -> IN_PROGRESS;
            case FAILED -> FAILED;
            case CONFIRMED -> CONFIRMED;
        };
    }
}

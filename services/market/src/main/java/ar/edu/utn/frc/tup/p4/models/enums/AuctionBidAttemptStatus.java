package ar.edu.utn.frc.tup.p4.models.enums;

/** Lifecycle of an idempotent auction bid request. */
public enum AuctionBidAttemptStatus {
    /** The request is waiting for its bid or increase confirmation. */
    PENDING,
    /** The request produced a confirmed bid revision. */
    CONFIRMED,
    /** The request was rejected without changing the confirmed bid. */
    REJECTED
}

package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/** Specific cause for exceptional expiration events. */
public enum ClosureCause {
    /** The correction did not arrive before its deadline. */
    CORRECTION_DEADLINE,
    /** The configured time-limit action closed the attempt without submission. */
    TIME_LIMIT_CLOSE,
    /** A submission was rejected by the late-delivery policy. */
    LATE_DELIVERY_REJECTED
}

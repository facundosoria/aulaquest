package ar.edu.utn.frc.tup.p4.reporting.services.projection;

/** Outcome of a closed challenge attempt, as the projector counts it. */
public enum ChallengeVerdict {

    /** The attempt passed: counts as an attempt and a pass. */
    APPROVED,

    /** The attempt failed: counts as an attempt and a failure. */
    DISAPPROVED,

    /** Closed without a verdict (aborted or unknown status): activity only. */
    NONE
}

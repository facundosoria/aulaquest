package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * How a challenge of a student was settled (V30). An open challenge has no
 * outcome yet.
 */
public enum ChallengeOutcomeStatus {

    /** An attempt passed. */
    APPROVED,

    /** The last allowed attempt failed and none passed (PRD RF-DES-07). */
    FAILED
}

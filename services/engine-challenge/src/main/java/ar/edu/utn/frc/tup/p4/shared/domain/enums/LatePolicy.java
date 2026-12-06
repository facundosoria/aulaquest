package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * What a challenge does with a submission after its due date (G09-HU37).
 * Applied in G09-HU38.
 */
public enum LatePolicy {
    /** Accept it and mark it as late. */
    ACCEPT,
    /** Accept it, mark it as late and reduce its score. */
    ACCEPT_WITH_PENALTY,
    /** Reject it. */
    REJECT
}

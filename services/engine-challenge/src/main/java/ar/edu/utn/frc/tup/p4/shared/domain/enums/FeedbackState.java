package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Whether the technical feedback of an attempt can be shown, and why not (#316).
 *
 * <p>The academic result travels next to it in every state:
 * a missing feedback never hides the grade.
 */
public enum FeedbackState {
    /** The feedback of the correction that set the result is shown. */
    AVAILABLE,
    /** The result visibility policy hides the result and its feedback for now. */
    WITHHELD_BY_POLICY,
    /** The attempt has not been corrected yet. */
    NOT_CORRECTED,
    /** The attempt was corrected before the engine kept the correction reference. */
    NO_HISTORICAL_REFERENCE,
    /** Tema 05 could not answer now; the academic result is still returned. */
    TEMPORARILY_UNAVAILABLE,
    /** Theoretical attempts have no Tema 05 technical feedback. */
    NOT_PRACTICAL
}

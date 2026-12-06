package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * What happens when an attempt reaches its time limit (G09-HU37).
 * Applied in G09-HU39.
 */
public enum TimeLimitAction {
    /** Submit whatever the student has. */
    SUBMIT,
    /** Close the attempt without a verdict. */
    CLOSE,
    /** Keep it open and mark a later submission as late. */
    MARK_LATE
}

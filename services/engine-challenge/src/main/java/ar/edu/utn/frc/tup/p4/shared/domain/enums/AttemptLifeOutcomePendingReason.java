package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Why an attempt's life outcome is still
 * {@link AttemptLifeOutcomeStatus#PENDING} before it settles (issue #547):
 * awaiting manual correction, hidden results or an attempt still open. The
 * response field stays null for a closed attempt awaiting Accounting.
 */
public enum AttemptLifeOutcomePendingReason {
    /** The attempt is PENDING_MANUAL: waiting for a professor's correction. */
    AWAITING_MANUAL_CORRECTION,
    /** Results stay hidden until the exam or challenge closes. */
    RESULTS_HIDDEN,
    /** Not COMPLETED nor FAILED yet: asking again later can settle it. */
    NOT_SETTLED
}

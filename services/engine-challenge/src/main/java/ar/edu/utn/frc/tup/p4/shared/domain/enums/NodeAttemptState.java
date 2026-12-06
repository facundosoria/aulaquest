package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * What the engine can say about the attempt that represents a roadmap node (#316).
 *
 * <p>Roadmap shows "Ver feedback" only for {@link #COUNTED}; every other
 * state says why there is no counted attempt, so it never opens one.
 */
public enum NodeAttemptState {
    /** An attempt of the node counts under the challenge rule. */
    COUNTED,
    /** The student is still solving an attempt of the node and none counts yet. */
    IN_PROGRESS,
    /**
     * An attempt of the node is waiting for real correction
     * (SUBMITTED, EVALUATING, or PENDING_MANUAL).
     */
    PENDING_CORRECTION,
    /**
     * An attempt of the node was graded automatically, but its result stays
     * hidden from the student until the exam closes (or the AFTER_CLOSE
     * visibility opens).
     */
    RESULTS_HIDDEN,
    /** The attempts of the node closed without an academic result (expired, cancelled). */
    NO_RESULT,
    /** The student never attempted the challenge in the course. */
    NO_ATTEMPTS,
    /** Only attempts recorded before nodes were tracked: no result to show. */
    NO_HISTORICAL_REFERENCE
}

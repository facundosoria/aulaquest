package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;

/**
 * Decides whether an already pinned attempt may reach model inference now.
 *
 * <p>Three independent conditions are required: the attempt was inserted with the LLM
 * evaluator, the practical switch is enabled for the course, and the course's master AI
 * permission is enabled. Failing any of them never switches evaluators and never produces
 * a grade; the attempt waits or goes to teacher review. This type performs no I/O.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class RepositoryGradingActivation {

    /**
     * Evaluates the current conditions without dispatching anything.
     * @param attemptEvaluator evaluator pinned at attempt insertion
     * @param practicalSwitchEnabled practical switch currently reported for the course
     * @param permission current authoritative master permission
     * @return the next permitted action
     */
    public Decision decide(GradingEvaluator attemptEvaluator, boolean practicalSwitchEnabled, AiPermission permission) {
        if (attemptEvaluator == null) {
            throw new IllegalArgumentException("The pinned grading evaluator is required");
        }
        if (attemptEvaluator == GradingEvaluator.INTERNAL) {
            return Decision.INTERNAL_EVALUATION;
        }
        if (permission == null || permission == AiPermission.UNAVAILABLE) {
            return Decision.WAIT_FOR_PERMISSION;
        }
        if (permission == AiPermission.DISABLED) {
            return Decision.TEACHER_REVIEW;
        }
        return practicalSwitchEnabled ? Decision.READY_FOR_INFERENCE : Decision.TEACHER_REVIEW;
    }

    /**
     * Outcomes deliberately separate temporary permission uncertainty from a confirmed
     * disablement, and never include an automatic fallback to the internal evaluator.
     */
    public enum Decision {
        /** Pinned INTERNAL attempt; the existing evaluator handles it. */
        INTERNAL_EVALUATION,
        /** Master permission cannot be established right now; keep the attempt pending. */
        WAIT_FOR_PERMISSION,
        /** Confirmed disablement; the attempt remains for teacher review. */
        TEACHER_REVIEW,
        /** All three conditions hold; preparation may proceed, still subject to dispatch checks. */
        READY_FOR_INFERENCE
    }
}

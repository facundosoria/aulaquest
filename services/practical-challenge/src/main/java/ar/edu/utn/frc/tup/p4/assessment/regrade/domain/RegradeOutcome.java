package ar.edu.utn.frc.tup.p4.assessment.regrade.domain;

import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * What a {@code RegradeRunner} answers for one copy: a finished result, a failure with its reason, or
 * a pending execution identified by the sandbox id that will complete it later.
 *
 * @param status the state of the copy
 * @param quality the grade, or null when there is none
 * @param verdict the verdict, or null
 * @param feedback the feedback items, never null
 * @param sandboxExecutionId the execution of a pending copy, or null
 * @param errorReason the reason of an ERROR, or null
 * @param snapshot the platform commit the copy was run from, or null in local mode
 * @param typeGateMet whether the mandatory condition of the challenge type held; null when none applies. It is
 *        evidence for the plan retest and is not stored with the regrade
 */
@SuppressWarnings("PMD.CommentSize")
public record RegradeOutcome(RegradeStatus status, BigDecimal quality, Verdict verdict,
        List<FeedbackItem> feedback, String sandboxExecutionId, String errorReason, RegradeSnapshot snapshot,
        Boolean typeGateMet) {

    /** Reason of an ERROR when the runner threw or gave no outcome. */
    public static final String RUNNER_FAILED = AttemptRegrade.RUNNER_FAILED;

    /**
     * Copies the feedback so the outcome cannot be changed from outside.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public RegradeOutcome {
        feedback = feedback == null ? List.of() : List.copyOf(feedback);
    }

    /**
     * A copy that finished with a result.
     * @param status COMPLETED or NO_COMPILE
     * @param quality the grade
     * @param verdict the verdict
     * @param feedback the feedback items
     * @return the finished outcome
     */
    public static RegradeOutcome finished(RegradeStatus status, BigDecimal quality, Verdict verdict,
            List<FeedbackItem> feedback) {
        return finished(status, quality, verdict, feedback, null);
    }

    /**
     * A copy that finished with a result and the outcome of the mandatory condition of its challenge type.
     * @param status COMPLETED or NO_COMPILE
     * @param quality the grade
     * @param verdict the verdict
     * @param feedback the feedback items
     * @param typeGateMet whether the mandatory condition held, or null when none applies
     * @return the finished outcome
     */
    public static RegradeOutcome finished(RegradeStatus status, BigDecimal quality, Verdict verdict,
            List<FeedbackItem> feedback, Boolean typeGateMet) {
        return new RegradeOutcome(status, quality, verdict, feedback, null, null, null, typeGateMet);
    }

    /**
     * A copy that finished without a usable result, for an unspecified runner failure.
     * @return the ERROR outcome
     */
    public static RegradeOutcome failed() {
        return failed(RUNNER_FAILED, null);
    }

    /**
     * A copy that finished without a usable result.
     * @param reason why it has no result
     * @param snapshot the platform commit the copy was run from, or null
     * @return the ERROR outcome
     */
    public static RegradeOutcome failed(String reason, RegradeSnapshot snapshot) {
        return new RegradeOutcome(RegradeStatus.ERROR, null, null, List.of(), null, reason, snapshot, null);
    }

    /**
     * A copy whose result will arrive later from the sandbox.
     * @param sandboxExecutionId the execution to wait for
     * @param snapshot the platform commit the execution runs
     * @return the PENDING outcome
     */
    public static RegradeOutcome pending(String sandboxExecutionId, RegradeSnapshot snapshot) {
        return new RegradeOutcome(RegradeStatus.PENDING, null, null, List.of(), sandboxExecutionId, null, snapshot,
                null);
    }

    /**
     * Tells whether the result is still to come.
     * @return true while the copy is pending
     */
    public boolean isPending() {
        return status == RegradeStatus.PENDING;
    }
}

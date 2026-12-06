package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;

import java.time.Instant;

/**
 * What the submit route (CON-208) answers: the freeze of the attempt, whether this
 * call made it, and what became of the hand-over to the Sandbox.
 *
 * @param attemptId the attempt that was frozen
 * @param submittedSha the frozen head of the delivery branch
 * @param mode how the attempt was frozen ({@code MANUAL} for a freeze made by a submit, {@code AUTO_DEADLINE} when the deadline job froze
 *        the attempt first; legacy rows without a marker are {@code MANUAL})
 * @param frozenAt the instant of the freeze
 * @param alreadyFrozen true when the attempt was frozen before this call and nothing was done again
 * @param dispatchStatus status of the Sandbox hand-over of this call: the evaluation status when it
 *        ran, {@link #DISPATCH_FAILED} when it could not be handed over, or {@code null} on a repeated call
 * @param aiBudget what the attempt used of its assistant usage budget, or {@code null} when it has none
 * @param late true when the delivery was recorded after the academic deadline (a late delivery)
 */
@SuppressWarnings("PMD.CommentSize")
public record AssessmentSubmitResult(String attemptId, String submittedSha, String mode, Instant frozenAt,
        boolean alreadyFrozen, String dispatchStatus, AiBudget aiBudget, boolean late) {

    /** Freeze mode of an attempt submitted by the student (CON-208). */
    public static final String MODE_MANUAL = "MANUAL";

    /** Freeze mode of an attempt frozen by the deadline job before the submit arrived (SES-015, CON-208). */
    public static final String MODE_AUTO_DEADLINE = "AUTO_DEADLINE";

    /** Dispatch status when the frozen tree could not be handed over; the attempt stays frozen. */
    public static final String DISPATCH_FAILED = "DISPATCH_FAILED";

    /**
     * Builds the result of an attempt without usage budget.
     * @param attemptId the attempt that was frozen
     * @param submittedSha the frozen head of the delivery branch
     * @param mode how the attempt was frozen
     * @param frozenAt the instant of the freeze
     * @param alreadyFrozen true when the attempt was frozen before this call
     * @param dispatchStatus status of the Sandbox hand-over, or null
     */
    public AssessmentSubmitResult(String attemptId, String submittedSha, String mode, Instant frozenAt,
            boolean alreadyFrozen, String dispatchStatus) {
        this(attemptId, submittedSha, mode, frozenAt, alreadyFrozen, dispatchStatus, null, false);
    }

    /**
     * Builds the result of an attempt with its usage budget, delivered on time.
     * @param attemptId the attempt that was frozen
     * @param submittedSha the frozen head of the delivery branch
     * @param mode how the attempt was frozen
     * @param frozenAt the instant of the freeze
     * @param alreadyFrozen true when the attempt was frozen before this call
     * @param dispatchStatus status of the Sandbox hand-over, or null
     * @param aiBudget the usage budget, or null
     */
    public AssessmentSubmitResult(String attemptId, String submittedSha, String mode, Instant frozenAt,
            boolean alreadyFrozen, String dispatchStatus, AiBudget aiBudget) {
        this(attemptId, submittedSha, mode, frozenAt, alreadyFrozen, dispatchStatus, aiBudget, false);
    }

    /**
     * Gives the same result with the usage budget of the attempt.
     * @param budget the budget, or null
     * @return the result carrying the budget
     */
    public AssessmentSubmitResult withBudget(AiBudget budget) {
        return new AssessmentSubmitResult(attemptId, submittedSha, mode, frozenAt, alreadyFrozen, dispatchStatus,
                budget, late);
    }

    /**
     * Gives the same result telling whether the delivery was recorded after the academic deadline.
     * @param lateDelivery true when the freeze instant is after the academic deadline
     * @return the result carrying the lateness
     */
    public AssessmentSubmitResult withLate(boolean lateDelivery) {
        return new AssessmentSubmitResult(attemptId, submittedSha, mode, frozenAt, alreadyFrozen, dispatchStatus,
                aiBudget, lateDelivery);
    }
}

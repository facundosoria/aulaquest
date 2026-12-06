package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import lombok.Builder;
import lombok.Value;

/**
 * A sandbox result in the engine's own terms, already free of the bus and
 * HTTP contracts: which run it is and what it produced.
 */
@Value
@Builder
public class SandboxResult {

    /**
     * Id of the run within the sandbox, the key the pending execution is found by.
     */
    private final String sandboxExecutionId;

    /** Submission correlation from the completion notice, when supplied. */
    private final String attemptId;

    /**
     * Raw outcome of the run, or {@code null} if the run cannot be graded.
     */
    private final RunnerResult runnerResult;

    /**
     * How many tests the sandbox ran, or zero if it did not compile or was cut short.
     */
    private final int testsTotal;

    /**
     * Why the run cannot be graded and what to tell the student, or {@code null}
     * if it can be graded. It is set for failures that are deterministic (a
     * retry would end the same), so the correction is not left waiting: it goes to
     * the teacher for review.
     */
    private final String ungradedFeedback;

    /**
     * Why the run cannot be graded, stored with the correction; null if it can be.
     */
    private final CorrectionReason ungradedReason;

    /**
     * Whether the run has an outcome to aggregate.
     * @return {@code false} if the run has to be reviewed by the teacher instead
     */
    public boolean isGraded() {
        return ungradedFeedback == null;
    }
}

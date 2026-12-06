package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;

/**
 * Port that runs a re-correction copy without touching the attempt. It receives the copy, the
 * instructor tests and the pinned rubric, and answers with a finished outcome or with a pending
 * execution.
 *
 * <p>Phase 1 registers {@code LocalRegradeRunner} (synchronous, in memory, {@code mode=local}). Phase
 * 2 registers {@code SandboxRegradeRunner} (asynchronous, {@code mode=kafka}), which commits the copy
 * to a platform repository and dispatches it to the sandbox. {@code AttemptRegradeService} takes
 * whichever is registered through {@code ObjectProvider}; without one the route answers 503.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RegradeRunner {

    /**
     * Whether this runner consumes locally loaded instructor test sources.
     * @return false when the runner resolves immutable Git test references instead
     */
    default boolean requiresLocalTestFiles() {
        return true;
    }

    /**
     * Runs one copy of the submission.
     * @param request the copy and its inputs
     * @return the outcome, finished, failed or pending
     */
    RegradeOutcome run(RegradeRequest request);
}

package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import java.util.Optional;

/**
 * What a {@link SandboxDispatcher} hands back: either the sandbox's raw
 * outcome, available right away ({@link #completed}), or nothing yet
 * ({@link #pending}), because the run was only dispatched or the
 * sandbox could not be reached. A pending outcome can carry the id the
 * sandbox gave the run, which the engine writes in its pending execution so
 * the completion notice can be matched with it.
 */
public final class DispatchOutcome {

    /**
     * Shared instance of the outcome with no result and no run id yet.
     */
    private static final DispatchOutcome WITHOUT_RESULT = new DispatchOutcome(null, null);

    /**
     * The sandbox's raw outcome, or {@code null} while it is pending.
     */
    private final RunnerResult runnerResult;

    /**
     * Id the sandbox gave the run, or {@code null} if it is not known.
     */
    private final String sandboxExecutionId;

    private DispatchOutcome(RunnerResult result, String executionId) {
        this.runnerResult = result;
        this.sandboxExecutionId = executionId;
    }

    /**
     * Outcome of a run whose result is already known.
     * @param runnerResult the sandbox's raw outcome
     * @return the completed outcome
     */
    public static DispatchOutcome completed(RunnerResult runnerResult) {
        if (runnerResult == null) {
            throw new IllegalArgumentException("A completed outcome needs a runner result.");
        }
        return new DispatchOutcome(runnerResult, null);
    }

    /**
     * Outcome of a run whose result and run id are both unknown.
     * @return the pending outcome
     */
    public static DispatchOutcome pending() {
        return WITHOUT_RESULT;
    }

    /**
     * Outcome of a run that was dispatched and whose result is not known yet.
     * @param sandboxExecutionId the id of the sandbox run (its 202), or {@code null}
     * @return the pending outcome, carrying the id
     */
    public static DispatchOutcome pending(String sandboxExecutionId) {
        return sandboxExecutionId == null ? WITHOUT_RESULT : new DispatchOutcome(null, sandboxExecutionId);
    }

    /**
     * Whether the sandbox's result is still unknown.
     * @return {@code true} if there is no result yet
     */
    public boolean isPending() {
        return runnerResult == null;
    }

    /**
     * The sandbox's raw outcome.
     * @return the result, or empty while it is pending
     */
    public Optional<RunnerResult> getRunnerResult() {
        return Optional.ofNullable(runnerResult);
    }

    /**
     * The id the sandbox gave the run.
     * @return the id, or {@code null} while it is unknown
     */
    public String getSandboxExecutionId() {
        return sandboxExecutionId;
    }
}

package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.kafka.InvalidSandboxResultException;
import ar.edu.utn.frc.tup.p4.engine.kafka.ResultSchema;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionStatus;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultNotFoundException;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultProcessor;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultUnavailableException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Reads the run of a partial correction and finalizes it when it finished,
 * in the shape the configured {@link ResultSchema} selects.
 *
 * <p>The outcome is three-valued on purpose. A run still queued, running,
 * unknown or unreadable has to be waited for, but a run that failed inside the
 * sandbox is terminal: it will never change, and the sandbox says nothing about
 * the student's code, so it must not be graded. A boolean could not tell those
 * two apart, and collapsing both into "not finalized" made the sweeper re-read
 * the same dead run over HTTP on every sweep until its maximum age, roughly
 * sixty pointless reads per failed run. {@link Outcome#TERMINAL_FAILURE} lets
 * the caller close the correction at once, through
 * {@link #finalizeTerminalFailure(PendingRun)}. The run id is never replaced
 * either way, so a late result of that run is never lost.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SandboxRunReconciler {

    /**
     * Status of a run the sandbox has not started yet.
     */
    private static final String QUEUED = "QUEUED";

    /**
     * Status of a run the sandbox is executing.
     */
    private static final String RUNNING = "RUNNING";

    /**
     * Status of a run that failed inside the sandbox.
     */
    private static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    /**
     * Status of a run that failed on the sandbox infrastructure.
     */
    private static final String INFRA_ERROR = "INFRA_ERROR";

    /**
     * What a look at the run of a partial correction concluded.
     */
    public enum Outcome {

        /**
         * The run reached a final state and its correction was finalized.
         */
        FINALIZED,

        /**
         * The run failed inside the sandbox. It is terminal: it will never
         * change, and it says nothing about the student's code, so the
         * correction must not be graded and must not be read again. The caller
         * closes it at once through {@link #finalizeTerminalFailure(PendingRun)}.
         */
        TERMINAL_FAILURE,

        /**
         * The run is queued, running, unknown or unreadable. It has to be
         * looked at again on the next sweep, until its maximum age.
         */
        WAIT
    }

    /**
     * Reads the run from the sandbox.
     */
    private final SandboxResultClient resultClient;

    /**
     * Turns the bodies into the engine's terms.
     */
    private final SandboxResultAdapter adapter;

    /**
     * Finalizes a correction, the same way the listener does.
     */
    private final SandboxResultProcessor processor;

    /**
     * Sandbox client properties, including the schema mode.
     */
    private final SandboxClientProperties clientProperties;

    /**
     * Reads the run of a correction and finalizes it if it finished.
     * @param run the partial correction, which has a sandbox run id
     * @return {@link Outcome#FINALIZED} when the run reached a final state and
     *         was finalized, {@link Outcome#TERMINAL_FAILURE} when the sandbox
     *         itself failed the run, and {@link Outcome#WAIT} when it has to be
     *         looked at again
     */
    public Outcome reconcile(PendingRun run) {
        return switch (ResultSchema.of(clientProperties.getResultSchema())) {
            case V1 -> reconcileV1(run);
            case V2 -> reconcileV2(run);
            case GRADING_JOB -> reconcileGradingJob(run);
        };
    }

    /**
     * Gives up a run the sandbox itself failed, through the same processor a notice goes through:
     * the correction is closed as an environment failure, with the environment reason and feedback
     * and the terminal event Motor waits for. It is not a retry that was exhausted: the sandbox did
     * answer, nothing was exhausted, and no retry would change the outcome. Idempotent like any
     * other delivery: a correction that is not partial any more is ignored.
     * @param run the partial correction whose run the sandbox failed
     */
    public void finalizeTerminalFailure(PendingRun run) {
        processor.process(adapter.environmentFailure(run.sandboxExecutionId()));
    }

    private Outcome reconcileGradingJob(PendingRun run) {
        SandboxGradingJobPayload body;
        try {
            body = resultClient.fetchGradingJobResult(run.sandboxExecutionId());
        } catch (SandboxResultNotFoundException notKnownYet) {
            log.warn("The sandbox does not know the run {} of attempt {}: left as it is, it may still appear",
                    run.sandboxExecutionId(), run.attemptId());
            return Outcome.WAIT;
        } catch (SandboxResultUnavailableException unavailable) {
            log.warn("The run {} of attempt {} could not be read; it is looked at again next time",
                    run.sandboxExecutionId(), run.attemptId(), unavailable);
            return Outcome.WAIT;
        }
        String status = body.getStatus() == null ? "" : body.getStatus().trim().toUpperCase(Locale.ROOT);
        if (status.isEmpty() || QUEUED.equals(status) || RUNNING.equals(status)) {
            log.debug("The run {} of attempt {} is not final yet ({})", run.sandboxExecutionId(), run.attemptId(),
                    status);
            return Outcome.WAIT;
        }
        if (INTERNAL_ERROR.equals(status) || INFRA_ERROR.equals(status)) {
            log.warn("The run {} of attempt {} failed inside the sandbox (failure code {}): not graded, given up "
                    + "at once", run.sandboxExecutionId(), run.attemptId(),
                    body.getFailure() == null ? null : body.getFailure().getCode());
            return Outcome.TERMINAL_FAILURE;
        }
        try {
            processor.process(adapter.toResultGradingJob(run.sandboxExecutionId(), body));
            return Outcome.FINALIZED;
        } catch (InvalidSandboxResultException invalid) {
            log.warn("The result of run {} cannot be understood; it is looked at again next time",
                    run.sandboxExecutionId(), invalid);
            return Outcome.WAIT;
        }
    }

    private Outcome reconcileV1(PendingRun run) {
        SandboxExecutionResultPayload body;
        try {
            body = resultClient.fetchResult(run.sandboxExecutionId());
        } catch (SandboxResultNotFoundException notKnownYet) {
            log.warn("The sandbox does not know the run {} of attempt {}: left as it is, it may still appear",
                    run.sandboxExecutionId(), run.attemptId());
            return Outcome.WAIT;
        } catch (SandboxResultUnavailableException unavailable) {
            log.warn("The run {} of attempt {} could not be read; it is looked at again next time",
                    run.sandboxExecutionId(), run.attemptId(), unavailable);
            return Outcome.WAIT;
        }
        String status = body.getStatus() == null ? null : body.getStatus().trim().toUpperCase(Locale.ROOT);
        if (status == null) {
            return finalizeIfResult(run, body);
        }
        if (QUEUED.equals(status) || RUNNING.equals(status)) {
            log.debug("The run {} of attempt {} is still {}", run.sandboxExecutionId(), run.attemptId(), status);
            return Outcome.WAIT;
        }
        return reconcileTerminal(run, body, status);
    }

    private Outcome reconcileV2(PendingRun run) {
        SandboxNormalizedResultPayload body;
        try {
            body = resultClient.fetchNormalizedResult(run.sandboxExecutionId());
        } catch (SandboxResultNotFoundException notKnownYet) {
            log.warn("The sandbox does not know the run {} of attempt {}: left as it is, it may still appear",
                    run.sandboxExecutionId(), run.attemptId());
            return Outcome.WAIT;
        } catch (SandboxResultUnavailableException unavailable) {
            log.warn("The run {} of attempt {} could not be read; it is looked at again next time",
                    run.sandboxExecutionId(), run.attemptId(), unavailable);
            return Outcome.WAIT;
        }
        String status = body.getStatus();
        if (status == null || status.isBlank()) {
            log.debug("The run {} of attempt {} has no status yet", run.sandboxExecutionId(), run.attemptId());
            return Outcome.WAIT;
        }
        status = status.trim().toUpperCase(Locale.ROOT);
        if (QUEUED.equals(status) || RUNNING.equals(status)) {
            log.debug("The run {} of attempt {} is still {}", run.sandboxExecutionId(), run.attemptId(), status);
            return Outcome.WAIT;
        }
        if (INTERNAL_ERROR.equals(status) || INFRA_ERROR.equals(status)) {
            log.warn("The run {} of attempt {} failed inside the sandbox: not graded, given up at once",
                    run.sandboxExecutionId(), run.attemptId());
            return Outcome.TERMINAL_FAILURE;
        }
        try {
            processor.process(adapter.toResultV2(run.sandboxExecutionId(), body));
            return Outcome.FINALIZED;
        } catch (InvalidSandboxResultException invalid) {
            log.warn("The result of run {} cannot be understood; it is looked at again next time",
                    run.sandboxExecutionId(), invalid);
            return Outcome.WAIT;
        }
    }

    private Outcome reconcileTerminal(PendingRun run, SandboxExecutionResultPayload body, String status) {
        SandboxExecutionStatus terminal;
        try {
            terminal = SandboxExecutionStatus.valueOf(status);
        } catch (IllegalArgumentException unknownStatus) {
            log.warn("The run {} of attempt {} has an unknown status {}; it is looked at again next time",
                    run.sandboxExecutionId(), run.attemptId(), status);
            return Outcome.WAIT;
        }
        return switch (terminal) {
            case COMPLETED -> finalizeIfResult(run, body);
            case TIMEOUT, MEMORY_LIMIT -> {
                processor.process(adapter.cutShort(run.sandboxExecutionId()));
                yield Outcome.FINALIZED;
            }
            // No default: a new SandboxExecutionStatus must be given an outcome here instead of
            // silently inheriting "not graded".
            case INTERNAL_ERROR -> {
                log.warn("The run {} of attempt {} failed inside the sandbox: not graded, given up at once",
                        run.sandboxExecutionId(), run.attemptId());
                yield Outcome.TERMINAL_FAILURE;
            }
        };
    }

    private Outcome finalizeIfResult(PendingRun run, SandboxExecutionResultPayload body) {
        if (body.getResult() == null) {
            log.debug("The run {} of attempt {} has no result yet", run.sandboxExecutionId(), run.attemptId());
            return Outcome.WAIT;
        }
        try {
            processor.process(adapter.toResult(run.sandboxExecutionId(), body));
            return Outcome.FINALIZED;
        } catch (InvalidSandboxResultException invalid) {
            log.warn("The result of run {} cannot be understood; it is looked at again next time",
                    run.sandboxExecutionId(), invalid);
            return Outcome.WAIT;
        }
    }
}

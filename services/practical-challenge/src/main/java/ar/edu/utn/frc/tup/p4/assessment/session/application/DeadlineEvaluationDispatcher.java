package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.services.AttemptExecutionService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Sends the commit frozen by the deadline job (or by a manual submit whose hand-over failed) to the
 * evaluation pipeline, the same way a submit does: it reads the tree of the frozen commit from the
 * provider and dispatches it to the engine. The freeze already left a durable intent on the attempt
 * ({@code dispatch_pending}); this class clears it only once the Sandbox acknowledged the hand-over,
 * that is, when the attempt has a final correction or a {@code PARTIAL} one that carries the id of its
 * Sandbox run. A {@code PARTIAL} correction without that id (the engine stores it before reaching the
 * Sandbox, so an outage leaves exactly that) is not an acknowledgement: the intent stays and the next
 * sweep hands the solution over again, completing the same correction instead of storing another.
 * An acknowledged attempt is never dispatched again. Any failure is logged and counted and never
 * thrown, and leaves the intent set, because the retry walk is what bounds it: past
 * {@code app.assessment.deadline-freeze.max-dispatch-age} the intent stops being selected, and the
 * flag stays as the trail an operator needs and as the recovery a later deployment picks up with
 * nothing to repair. Only a failure that no retry can repair clears the intent with a logged reason:
 * a solution the engine rejects as invalid (for example beyond its file cap) and a correction the
 * dispatcher closed because the web stack of the challenge could not travel. An attempt whose Git
 * workspace is not configured does not clear it either, although no retry can repair it: the tree is
 * read before the engine stores any correction, so an attempt that has none yet would be left with
 * no correction, no intent and nothing the partial-correction sweeper could recover, exactly when
 * the operator is about to configure the missing workspace. The age window ends that retry instead.
 * The Sandbox request carries the attempt id as its idempotency key.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class DeadlineEvaluationDispatcher {

    /** Reads the tree of the frozen commit. */
    private final WorkspaceService workspace;

    /** Dispatches a frozen attempt to the evaluation pipeline. */
    private final AttemptExecutionService execution;

    /** The corrections of the attempts, read to know whether the Sandbox acknowledged the hand-over. */
    private final EngineCorrectionJpaRepository corrections;

    /** The durable dispatch intent. */
    private final PendingDispatchRepository pending;

    /** Counters of the sessions. */
    private final SessionMetrics metrics;

    /**
     * What one dispatch of a frozen attempt concluded. A boolean could not tell a hand-over the
     * Sandbox has not taken yet from a failure no retry can repair, and the caller logs and counts
     * each one differently.
     */
    public enum Outcome {

        /**
         * The Sandbox acknowledged the evaluation: the durable intent was cleared.
         */
        ACKNOWLEDGED,

        /**
         * The hand-over did not reach the Sandbox (a transient failure, or a Git workspace that is
         * not configured yet). The intent stays and a later sweep retries it, until the intent
         * outlives the retry window.
         */
        RETRY,

        /**
         * No retry can repair it. The intent was cleared with a logged reason and the attempt is
         * never dispatched again.
         */
        ABANDONED
    }

    /**
     * Creates the dispatcher.
     * @param workspaceService reads the tree of the frozen commit
     * @param executionService dispatches a frozen attempt to the evaluation pipeline
     * @param correctionRepository the corrections of the attempts
     * @param pendingDispatches the durable dispatch intent
     * @param sessionMetrics counters of the sessions
     */
    public DeadlineEvaluationDispatcher(WorkspaceService workspaceService, AttemptExecutionService executionService,
            EngineCorrectionJpaRepository correctionRepository, PendingDispatchRepository pendingDispatches,
            SessionMetrics sessionMetrics) {
        this.workspace = workspaceService;
        this.execution = executionService;
        this.corrections = correctionRepository;
        this.pending = pendingDispatches;
        this.metrics = sessionMetrics;
    }

    /**
     * Dispatches the frozen commit of an attempt for evaluation and clears the durable intent
     * once the Sandbox acknowledged it; never throws.
     * @param attemptId the frozen attempt
     * @param commitSha the frozen commit
     * @param frozenAt the instant of the freeze
     * @return {@link Outcome#ACKNOWLEDGED} when the evaluation was acknowledged and the intent
     *         cleared, {@link Outcome#RETRY} when the intent stays for a later sweep, and
     *         {@link Outcome#ABANDONED} when no retry can repair it and the intent was cleared
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public Outcome dispatch(String attemptId, String commitSha, Instant frozenAt) {
        try {
            if (!corrections.existsAcknowledgedEvaluation(attemptId)) {
                if (corrections.existsByAttemptIdAndStatusAndReason(attemptId, EngineCorrectionStatus.ERROR,
                        CorrectionReason.WEB_STACK_NOT_DISPATCHABLE)) {
                    // The dispatcher already refused it and the sweeper closed it: no hand-over can grade this
                    // attempt while its web stack cannot travel, so the intent stops retrying instead of storing
                    // another partial correction on every sweep.
                    metrics.sweepFailed("deadline-dispatch-not-dispatchable");
                    log.error("Attempt {} was closed because its web stack could not travel to the sandbox: its "
                            + "dispatch intent is cleared instead of retried, like the correction", attemptId);
                    pending.clear(attemptId);
                    return Outcome.ABANDONED;
                }
                handOver(attemptId, commitSha, frozenAt);
                if (!corrections.existsAcknowledgedEvaluation(attemptId)) {
                    log.warn("Attempt {} is frozen but the Sandbox did not acknowledge its evaluation yet; "
                            + "the intent stays for the next sweep", attemptId);
                    return Outcome.RETRY;
                }
            }
            pending.clear(attemptId);
            return Outcome.ACKNOWLEDGED;
        } catch (InvalidEvaluationRequestException invalid) {
            metrics.sweepFailed("deadline-dispatch-invalid");
            log.error("Attempt {} can never be evaluated by the engine ({}): its dispatch intent is cleared "
                    + "instead of retried", attemptId, invalid.getMessage());
            clearQuietly(attemptId);
            return Outcome.ABANDONED;
        } catch (WorkspaceNotConfiguredException unconfigured) {
            // The tree is read before the engine stores a correction, so the attempt usually has none
            // here. Clearing the intent would leave it with no correction, no intent and nothing the
            // partial-correction sweeper could recover, when configuring the workspace is exactly what
            // the operator is about to do. The retry window ends these attempts instead.
            metrics.sweepFailed("deadline-dispatch-unconfigured");
            log.error("Attempt {} is frozen and its Git workspace is not configured ({}): its dispatch intent "
                    + "stays so the attempt is recovered once the workspace exists", attemptId,
                    unconfigured.getMessage());
            return Outcome.RETRY;
        } catch (RuntimeException failure) {
            metrics.sweepFailed("deadline-dispatch");
            log.error("Attempt {} is frozen but its evaluation was not dispatched: {}: {}", attemptId,
                    failure.getClass().getSimpleName(), failure.getMessage());
            return Outcome.RETRY;
        }
    }

    private void handOver(String attemptId, String commitSha, Instant frozenAt) {
        List<WorkspaceFile> files = workspace.getFilesForAttempt(attemptId, commitSha);
        List<FileContent> solution = files.stream()
                .map(file -> FileContent.builder().path(file.path()).content(file.content()).build())
                .toList();
        execution.execute(attemptId, solution, frozenAt);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void clearQuietly(String attemptId) {
        try {
            pending.clear(attemptId);
        } catch (RuntimeException failure) {
            log.error("The dispatch intent of attempt {} could not be cleared: {}", attemptId,
                    failure.getClass().getSimpleName());
        }
    }
}

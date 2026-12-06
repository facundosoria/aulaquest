package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.WebStackNotDispatchableException;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxIdempotencyConflictException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Retry queue of the corrections still waiting for the sandbox
 * ({@code PARTIAL}), for when the event never comes: the POST never left, the
 * notice was dropped, or the run is slow. Only registered in {@code kafka}
 * mode. Each sweep takes the partial corrections older than a threshold and,
 * for every one:
 * <ul>
 *   <li>with a sandbox run id, <b>always reads the run first</b> through
 *   {@link SandboxRunReconciler}: a finished one is finalized through the same
 *   path as the listener; one that is queued, running, unknown to the sandbox
 *   (a {@code 404} is treated as transient) or unreadable is left for the next
 *   sweep; one that failed inside the sandbox is terminal, so it is closed at
 *   once as an environment failure, not as a retry that ran out, instead of
 *   being read again on every sweep until the maximum age. The id is never
 *   replaced and the solution is never handed over again, so a late result of
 *   that run is never lost;</li>
 *   <li>without one (the POST never left or failed), hands the solution to the
 *   sandbox again and records the id if it comes back with one.</li>
 * </ul>
 * Giving up ({@code ERROR}, announced to Motor so it stops waiting) happens as
 * soon as the run failed inside the sandbox (as an environment failure: the
 * sandbox's own {@code INTERNAL_ERROR} or {@code INFRA_ERROR} says nothing about
 * the student's code), when there is no id and the retries are exhausted, or
 * when the correction outlived the maximum age without reaching a final state. A
 * correction with an id is never given up without reading the sandbox first. One
 * correction failing never stops the others, and two writers racing for the same
 * correction (this and the listener) cannot both win. A correction given up for lack of an answer
 * ({@code RETRY_EXHAUSTED}) can be put back in the queue by a teacher, which restarts its retries and its
 * clock; the retries are spaced with a growing, capped pause (see {@link EngineSweeperProperties}).
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
// The Javadoc documents the retry/give-up contract (maxRetries, maxAge) and is longer than PMD's CommentSize limit.
@SuppressWarnings("PMD.CommentSize")
public class PartialCorrectionSweeper {

    /**
     * Thresholds and batch size.
     */
    private final EngineSweeperProperties properties;

    /**
     * Reads and writes the partial corrections.
     */
    private final PartialCorrectionStore store;

    /**
     * The engine, whose dispatcher hands a solution to the sandbox.
     */
    private final EngineService engineService;

    /**
     * Where the delivered solution is read from; absent until someone provides it.
     */
    private final Optional<SolutionSnapshotProvider> snapshotProvider;

    /**
     * Reads and finalizes the run of a correction that has a sandbox run id.
     */
    private final SandboxRunReconciler reconciler;

    /**
     * Runs one sweep on the configured pace.
     */
    @Scheduled(fixedDelayString = "${app.engine.sweeper.interval-ms:60000}",
            initialDelayString = "${app.engine.sweeper.interval-ms:60000}")
    public void sweepOnSchedule() {
        sweep(Instant.now());
    }

    /**
     * Looks at every partial correction that has waited long enough.
     * @param now the instant of the sweep
     */
    public void sweep(Instant now) {
        List<PendingRun> stale = store.findStale(now.minus(properties.getMinAge()), properties.getBatchSize());
        for (PendingRun run : stale) {
            try {
                reconcile(run, now);
            } catch (RuntimeException failure) {
                log.warn("The sweep of attempt {} failed; it is looked at again next time", run.attemptId(), failure);
            }
        }
    }

    private void reconcile(PendingRun run, Instant now) {
        boolean expired = run.queuedAt().plus(properties.getMaxAge()).isBefore(now);
        if (run.sandboxExecutionId() != null) {
            SandboxRunReconciler.Outcome outcome = reconciler.reconcile(run);
            // A run that failed inside the sandbox will never change, so waiting for its maximum
            // age buys nothing but a dead HTTP read and a warning on every single sweep. It is
            // closed now, as an environment failure: the sandbox did answer, so this is not a
            // retry that ran out of attempts.
            if (outcome == SandboxRunReconciler.Outcome.TERMINAL_FAILURE) {
                reconciler.finalizeTerminalFailure(run);
            } else if (outcome == SandboxRunReconciler.Outcome.WAIT && expired) {
                store.giveUp(run.correctionId());
            }
        } else if (expired) {
            store.giveUp(run.correctionId());
        } else if (!isDue(run, now)) {
            log.debug("Attempt {} is not due for a retry yet", run.attemptId());
        } else if (run.retryCount() >= properties.getMaxRetries()) {
            store.giveUp(run.correctionId());
        } else {
            redispatch(run);
        }
    }

    /**
     * Whether the next retry of a correction is due. The pauses between retries grow (see
     * {@link EngineSweeperProperties#retryDueAfter(int)}) and count from when the correction entered
     * the queue, so the retries are spaced and a sandbox that is down for long is not hammered.
     * @param run the partial correction
     * @param now the instant of the sweep
     * @return {@code true} if the correction can be looked at now
     */
    private boolean isDue(PendingRun run, Instant now) {
        return !run.queuedAt().plus(properties.retryDueAfter(run.retryCount())).isAfter(now);
    }

    /**
     * Hands the solution to the sandbox again. It only happens for a correction
     * with no run id, so there is no old run to lose. Every call counts as a
     * retry, even the ones that could not go out, so a correction that can never
     * be sent is eventually given up instead of retried forever. The
     * idempotency key of the dispatch stays the attempt id, and its content is the one pinned at the first
     * dispatch (see {@code SandboxDispatchPins}). Confirmed with the sandbox team: the same key and content answer
     * with the same run and its real state, even a failed one (terminal, never run again), so a hand-over whose
     * answer was lost comes back with the run that already exists; the same key with different content is a
     * {@code 409 SANDBOX_IDEMPOTENCY_CONFLICT}, handled apart, and a suffix on the key is not accepted.
     * @param run the partial correction whose solution is handed over again
     */
    private void redispatch(PendingRun run) {
        Optional<List<SourceFile>> files = snapshotProvider.flatMap(provider -> provider.findFiles(run.attemptId()));
        Optional<EvaluationProfile> profile = files.isEmpty() ? Optional.empty() : store.findProfile(run.correctionId());
        if (files.isEmpty() || profile.isEmpty()) {
            log.warn("The solution of attempt {} cannot be read, so it cannot be handed over again", run.attemptId());
            store.recordRetry(run.correctionId(), null);
            return;
        }
        try {
            String testsSha = store.pinnedTests(run.correctionId());
            DispatchOutcome outcome = testsSha == null
                    ? engineService.dispatchOnly(run.attemptId(), files.get(), profile.get())
                    : engineService.dispatchOnly(run.attemptId(), files.get(), profile.get(), testsSha);
            store.recordRetry(run.correctionId(), outcome.getSandboxExecutionId());
        } catch (WebStackNotDispatchableException notDispatchable) {
            log.warn("Attempt {} will never be dispatched without running its web stack as a console ({}); "
                    + "closing the correction at once instead of retrying", run.attemptId(),
                    notDispatchable.getMessage());
            store.closeNotDispatchable(run.correctionId());
        } catch (SandboxIdempotencyConflictException conflict) {
            log.error("The sandbox answered an idempotency conflict to the dispatch of attempt {} ({}): it already holds "
                    + "a run for it with different content, which no retry changes; closing the correction",
                    run.attemptId(), conflict.getMessage());
            store.closeOnIdempotencyConflict(run.correctionId());
        } catch (SandboxRejectedException rejected) {
            log.warn("The bundle of attempt {} was rejected by the sandbox ({}); giving up instead of retrying",
                    run.attemptId(), rejected.getMessage());
            store.giveUp(run.correctionId());
        } catch (RuntimeException failure) {
            log.warn("The solution of attempt {} could not be handed over again", run.attemptId(), failure);
            store.recordRetry(run.correctionId(), null);
        }
    }
}

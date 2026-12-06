package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineFreezeProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.OverdueAttemptRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.OverdueAttemptRepository.OverdueAttempt;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * The deadline freeze job (SES-015, SES-016): freezes the attempts whose deadline passed without
 * a submit. The first run, a few seconds after the start, catches up everything that became
 * overdue while no instance was running; later runs take what became overdue since. A run walks
 * the backlog in bounded batches, oldest deadline first, and takes the sweep lock so a single
 * instance works at a time. A failure on one attempt is logged and counted and never stops the
 * others; it is retried by the next run.
 *
 * <p>The same run also retries the evaluation of the frozen attempts whose dispatch to the Sandbox
 * was never acknowledged ({@code dispatch_pending}, SES-015, GIT-014): it re-reads the tree at the
 * stored commit and dispatches it again, with the same lock and bounds. A retry never freezes again
 * and never publishes {@code ATTEMPT_FINALIZED} or {@code ATTEMPT_FROZEN} again.
 *
 * <p>The job runs unless {@code app.assessment.deadline-freeze.enabled} is explicitly false. It is
 * deliberately independent of {@code app.assessment.enabled}: attempts already in environment mode
 * keep being frozen, and a restart with the flag off still catches them up (SES-012).
 */
@Slf4j
@Component
@ConditionalOnExpression("${app.assessment.deadline-freeze.enabled:true}")
@SuppressWarnings("PMD.CommentSize")
public class DeadlineFreezeSweeper {

    /** Freezes one attempt. */
    private final DeadlineFreezeService freezes;

    /** The attempts that are overdue. */
    private final OverdueAttemptRepository overdue;

    /** Retries the evaluations that were not acknowledged. */
    private final PendingDispatchRetrier retrier;

    /** Makes a single instance sweep at a time. */
    private final DeadlineSweepLock lock;

    /** Settings of the job. */
    private final DeadlineFreezeProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Counters of the sessions. */
    private final SessionMetrics metrics;

    /**
     * Creates the sweeper.
     * @param freezeService freezes one attempt
     * @param overdueAttempts the attempts that are overdue
     * @param pendingRetrier retries the evaluations that were not acknowledged
     * @param sweepLock makes a single instance sweep at a time
     * @param freezeProperties settings of the job
     * @param timeSource time source
     * @param sessionMetrics counters of the sessions
     */
    public DeadlineFreezeSweeper(DeadlineFreezeService freezeService, OverdueAttemptRepository overdueAttempts,
            PendingDispatchRetrier pendingRetrier, DeadlineSweepLock sweepLock, DeadlineFreezeProperties freezeProperties, Clock timeSource,
            SessionMetrics sessionMetrics) {
        this.freezes = freezeService;
        this.overdue = overdueAttempts;
        this.retrier = pendingRetrier;
        this.lock = sweepLock;
        this.properties = freezeProperties;
        this.clock = timeSource;
        this.metrics = sessionMetrics;
    }

    /** Runs one sweep when no other instance is running it. */
    @Scheduled(initialDelayString = "${app.assessment.deadline-freeze.initial-delay:PT10S}",
            fixedDelayString = "${app.assessment.deadline-freeze.interval:PT30S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void sweepDeadlines() {
        try {
            if (!lock.runExclusive(this::sweep)) {
                log.debug("Deadline sweep skipped: another run holds it");
            }
        } catch (RuntimeException failure) {
            metrics.sweepFailed("deadline-freeze");
            log.error("Deadline sweep failed: {}", failure.getClass().getSimpleName());
        }
    }

    /**
     * Retries the pending evaluations, then freezes what is overdue, in batches, until nothing is
     * left or the run reaches its limit. The retries go first so an attempt frozen in this very run,
     * which was just dispatched inline, is not dispatched a second time.
     * @return how many attempts this run froze
     */
    int sweep() {
        Instant now = clock.instant();
        retrier.retryPending(now);
        int frozen = 0;
        Instant afterDeadline = Instant.EPOCH;
        String afterId = "";
        for (int batch = 0; batch < properties.maxBatchesPerRun(); batch++) {
            List<OverdueAttempt> due = overdue.findOverdue(now, afterDeadline, afterId,
                    PageRequest.ofSize(properties.batchSize()));
            if (due.isEmpty()) {
                break;
            }
            for (OverdueAttempt attempt : due) {
                frozen += freezeOne(attempt.getId(), now);
            }
            OverdueAttempt last = due.get(due.size() - 1);
            afterDeadline = last.getDeadline();
            afterId = last.getId();
        }
        if (frozen > 0) {
            log.info("Deadline sweep froze {} attempt(s)", frozen);
        }
        return frozen;
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private int freezeOne(String attemptId, Instant now) {
        try {
            DeadlineFreezeService.Outcome outcome = freezes.freezeIfDue(attemptId, now);
            if (outcome == DeadlineFreezeService.Outcome.HEAD_UNAVAILABLE) {
                metrics.sweepFailed("deadline-freeze");
                log.warn("Attempt {} stays open: its delivery head could not be read, the next run retries it",
                        attemptId);
            }
            return outcome == DeadlineFreezeService.Outcome.FROZEN ? 1 : 0;
        } catch (RuntimeException failure) {
            metrics.sweepFailed("deadline-freeze");
            log.error("Attempt {} could not be frozen at its deadline: {}", attemptId,
                    failure.getClass().getSimpleName());
            return 0;
        }
    }
}

package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineFreezeProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository.PendingDispatch;

import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Retries the evaluation of the frozen attempts whose dispatch to the Sandbox was never
 * acknowledged ({@code dispatch_pending}, SES-015, GIT-014). It walks them in the same bounded
 * batches as the deadline sweep, re-reads the tree at the stored commit through
 * {@link DeadlineEvaluationDispatcher} and leaves the intent set when the retry failed. It never
 * freezes an attempt and never publishes an event: the freeze already happened. Every retry is
 * logged and counted by what it concluded: acknowledged, still pending (a later run retries it),
 * or abandoned by the dispatcher because no retry can repair it, which is not a pending intent
 * any more.
 *
 * <p>The walk only takes the intents whose freeze is still inside
 * {@link DeadlineFreezeProperties#maxDispatchAge()}. Past that age the retry is pointless work — an
 * intent that no sweep acknowledged in that window is a deployment gap or a dead dependency, not a
 * slow one — so the attempt is left with {@code dispatch_pending} set and stops being selected,
 * instead of being re-dispatched, logged and counted forever. The flag stays as the trail an
 * operator needs to find the attempt, and a later deployment that widens the window picks it up
 * again without any state to repair.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class PendingDispatchRetrier {

    /** The frozen attempts whose evaluation was not acknowledged yet. */
    private final PendingDispatchRepository pending;

    /** Sends a frozen commit to the evaluation and clears the intent once acknowledged. */
    private final DeadlineEvaluationDispatcher dispatcher;

    /** Settings of the job. */
    private final DeadlineFreezeProperties properties;

    /** Counters of the sessions. */
    private final SessionMetrics metrics;

    /**
     * Creates the retrier.
     * @param pendingDispatches the frozen attempts whose evaluation was not acknowledged yet
     * @param evaluationDispatcher sends a frozen commit to the evaluation
     * @param freezeProperties settings of the job
     * @param sessionMetrics counters of the sessions
     */
    public PendingDispatchRetrier(PendingDispatchRepository pendingDispatches,
            DeadlineEvaluationDispatcher evaluationDispatcher, DeadlineFreezeProperties freezeProperties,
            SessionMetrics sessionMetrics) {
        this.pending = pendingDispatches;
        this.dispatcher = evaluationDispatcher;
        this.properties = freezeProperties;
        this.metrics = sessionMetrics;
    }

    /**
     * Dispatches again the pending evaluations, in batches, until nothing is left or the run
     * reaches its limit. A failure on one attempt is logged and counted and never stops the others.
     * @param now the instant of the run, which fixes the oldest intent still worth a retry
     * @return how many evaluations were acknowledged by this run
     */
    public int retryPending(Instant now) {
        Instant notOlderThan = now.minus(properties.maxDispatchAge());
        String afterId = "";
        int acknowledged = 0;
        for (int batch = 0; batch < properties.maxBatchesPerRun(); batch++) {
            List<PendingDispatch> due = pending.findPending(afterId, notOlderThan,
                    PageRequest.ofSize(properties.batchSize()));
            if (due.isEmpty()) {
                break;
            }
            for (PendingDispatch attempt : due) {
                acknowledged += retryOne(attempt);
            }
            afterId = due.get(due.size() - 1).getId();
        }
        if (acknowledged > 0) {
            log.info("Deadline sweep re-dispatched the evaluation of {} frozen attempt(s)", acknowledged);
        }
        return acknowledged;
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private int retryOne(PendingDispatch attempt) {
        DeadlineEvaluationDispatcher.Outcome outcome;
        try {
            outcome = dispatcher.dispatch(attempt.getId(), attempt.getSubmittedSha(), attempt.getFrozenAt());
        } catch (RuntimeException failure) {
            metrics.sweepFailed("deadline-dispatch-retry");
            log.error("Attempt {} evaluation could not be re-dispatched: {}", attempt.getId(),
                    failure.getClass().getSimpleName());
            return 0;
        }
        return switch (outcome) {
            case ACKNOWLEDGED -> 1;
            case RETRY -> {
                metrics.sweepFailed("deadline-dispatch-retry");
                log.warn("Attempt {} keeps its evaluation pending: the next run retries it, until the intent "
                        + "outlives the retry window", attempt.getId());
                yield 0;
            }
            case ABANDONED -> {
                metrics.sweepFailed("deadline-dispatch-abandoned");
                log.warn("Attempt {} was abandoned while retrying: its dispatch intent was cleared, so no run "
                        + "retries it again", attempt.getId());
                yield 0;
            }
        };
    }
}

package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Recovers committed evidence missed between sandbox completion and reservation.
 *
 * <p>A run that cannot be prepared is not retried on every tick: the failure is remembered per
 * run, waited out with a growing delay and reported once with the detail of the exception. A
 * {@link GradingPlanConflictException} asserts durable state that no later pass can change (an
 * immutable pin, the frozen delivery or an already allocated run), so it is quarantined at once
 * instead of keeping the scheduler busy forever. Only a restart reconsiders a quarantined run,
 * which is also the moment a data repair or a newer build can make it routable again.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "app.engine.grading.recovery.enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class RepositoryGradingRoutingJob {

    /** Upper bound of candidates prepared per tick. */
    private static final int MAX_BATCH = 100;

    /** Committed candidates only; no source content is read while scanning. */
    private final ExecutionJpaRepository executions;
    /** Independent transactional preparation for each candidate. */
    private final RepositoryGradingRouteTrigger trigger;
    /** Waits are measured against the shared clock, so tests can fix them. */
    private final Clock clock;
    /** Shares the bounded recovery batch configuration. */
    @Value("${app.engine.grading.recovery.batch-size:20}")
    private int batchSize;
    /** First wait after a failed preparation; it doubles with every further failure. */
    @Value("${app.engine.grading.recovery.retry-delay-ms:10000}")
    private long retryDelayMs;
    /** Upper bound of the wait between two preparations of the same run. */
    @Value("${app.engine.grading.recovery.retry-max-delay-ms:300000}")
    private long retryMaxDelayMs;
    /** Failures of one run that are retried before it is left to an operator. */
    @Value("${app.engine.grading.recovery.retry-max-attempts:8}")
    private int retryMaxAttempts;
    /** Rotates over candidates so invalid ones cannot starve later submissions. */
    private int nextPage;
    /** Failures seen by this instance, so a broken run is not prepared on every tick. */
    private final Map<String, Deferral> deferrals = new ConcurrentHashMap<>();

    /**
     * Prepares the due candidates of one bounded page; a bad attempt never prevents the rest of the
     * batch from being prepared.
     */
    @Scheduled(fixedDelayString = "${app.engine.grading.recovery.interval-ms:5000}")
    public void tick() {
        int bounded = Math.max(1, Math.min(batchSize, MAX_BATCH));
        var runs = executions.findUnroutedGradingRuns(PageRequest.of(nextPage, bounded));
        nextPage = runs.size() < bounded ? 0 : nextPage + 1;
        long now = clock.millis();
        for (String run : runs) {
            if (isDue(run, now)) {
                prepare(run, now);
            }
        }
    }

    private boolean isDue(String run, long now) {
        var deferral = deferrals.get(run);
        return deferral == null || (!deferral.quarantined() && deferral.readyAt() <= now);
    }

    private void prepare(String run, long now) {
        try {
            trigger.afterInternalCorrection(run);
            deferrals.remove(run);
        } catch (GradingPlanConflictException conflict) {
            quarantine(run, conflict);
        } catch (RuntimeException failure) {
            defer(run, failure, now);
        }
    }

    private void quarantine(String run, GradingPlanConflictException conflict) {
        deferrals.compute(run, (key, previous) -> {
            if (previous == null || !previous.quarantined()) {
                log.warn("GRADING_ROUTING_QUARANTINED sandboxRun={} reason={} detail={}", run,
                        conflict.getClass().getSimpleName(), conflict.getMessage());
            }
            return Deferral.quarantined(previous == null ? 1 : previous.failures() + 1);
        });
    }

    private void defer(String run, RuntimeException failure, long now) {
        deferrals.compute(run, (key, previous) -> {
            int failures = previous == null ? 1 : previous.failures() + 1;
            if (failures >= retryMaxAttempts) {
                if (previous == null || !previous.quarantined()) {
                    log.warn("GRADING_ROUTING_ABANDONED sandboxRun={} failures={} reason={} detail={}", run,
                            failures, failure.getClass().getSimpleName(), failure.getMessage());
                }
                return Deferral.quarantined(failures);
            }
            long wait = waitBefore(failures);
            if (previous == null) {
                log.warn("GRADING_ROUTING_DEFERRED sandboxRun={} failures={} retryInMs={} reason={} detail={}",
                        run, failures, wait, failure.getClass().getSimpleName(), failure.getMessage());
            }
            return new Deferral(failures, now + wait, false);
        });
    }

    private long waitBefore(int failures) {
        long base = Math.max(1, retryDelayMs);
        long cap = Math.max(base, retryMaxDelayMs);
        long wait = base;
        for (int attempt = 1; attempt < failures && wait < cap; attempt++) {
            wait = wait > cap / 2 ? cap : wait * 2;
        }
        return wait;
    }

    /**
     * What this instance remembers of one run between ticks.
     * @param failures consecutive failures observed
     * @param readyAt earliest instant, in epoch milliseconds, of the next preparation
     * @param quarantined true when no further preparation is attempted until the next start
     */
    private record Deferral(int failures, long readyAt, boolean quarantined) {

        /**
         * A run whose preparation no retry of this instance can commit.
         *
         * @param failures consecutive failures observed
         * @return the deferral that keeps the run out of every later pass
         */
        private static Deferral quarantined(int failures) {
            return new Deferral(failures, Long.MAX_VALUE, true);
        }
    }
}

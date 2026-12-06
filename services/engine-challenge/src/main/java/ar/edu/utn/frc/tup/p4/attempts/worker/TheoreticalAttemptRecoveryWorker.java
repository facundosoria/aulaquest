package ar.edu.utn.frc.tup.p4.attempts.worker;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Schedules theoretical recovery reads and refreshes the pending gauges. */
@Component
@ConditionalOnProperty(prefix = "app.theoretical-challenge.reconciliation", name = "enabled", havingValue = "true")
public class TheoreticalAttemptRecoveryWorker {
    /** Pending revisions of either source after the last run. */
    public static final String PENDING_METRIC = "grade.rectification.pending";
    /** Age in seconds of the oldest pending revision; alerts on a stuck one. */
    public static final String PENDING_AGE_METRIC = "grade.rectification.pending.oldest.seconds";

    /** Theoretical recovery operation. */
    private final TheoreticalAttemptRecovery recovery;
    /** Received revisions and their application state. */
    private final AttemptGradeRevisionRepository revisions;
    /** Time that ages the oldest pending revision. */
    private final Clock clock;
    /** Pending revisions gauge value. */
    private final AtomicLong pending = new AtomicLong();
    /** Oldest pending revision age gauge value. */
    private final AtomicLong pendingAgeSeconds = new AtomicLong();

    /** Creates the scheduled adapter.
     * @param theoreticalRecovery theoretical fact reconciliation operation
     * @param revisionRepository revision persistence
     * @param timeSource application clock
     * @param registry rectification telemetry
     */
    public TheoreticalAttemptRecoveryWorker(TheoreticalAttemptRecovery theoreticalRecovery,
            AttemptGradeRevisionRepository revisionRepository, Clock timeSource, MeterRegistry registry) {
        recovery = theoreticalRecovery;
        revisions = revisionRepository;
        clock = timeSource;
        registry.gauge(PENDING_METRIC, pending);
        registry.gauge(PENDING_AGE_METRIC, pendingAgeSeconds);
    }

    /** Recovers first grades, then refreshes the pending-revision gauges. */
    @Scheduled(fixedDelayString = "${app.theoretical-challenge.reconciliation.interval-ms:60000}",
            initialDelayString = "${app.theoretical-challenge.reconciliation.initial-delay-ms:60000}",
            scheduler = "attemptRecoveryTaskScheduler")
    public void reconcile() {
        recovery.reconcile();
        pending.set(revisions.countByApplicationStatus(AttemptGradeRectification.PENDING));
        pendingAgeSeconds.set(revisions.findFirstByApplicationStatusOrderByReceivedAtAsc(
                        AttemptGradeRectification.PENDING)
                .map(oldest -> Duration.between(oldest.getReceivedAt(), clock.instant()).toSeconds())
                .orElse(0L));
    }
}

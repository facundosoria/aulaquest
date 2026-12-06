package ar.edu.utn.frc.tup.p4.outbox.service;

import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;

/**
 * Reports the outbox backlog from aggregate counts: publishable events,
 * the age of the oldest one, and claims past the stale threshold. Values are
 * read on scrape and recomputed once per {@link #REFRESH_SECONDS}.
 */
@RequiredArgsConstructor
public class OutboxBacklogMetrics implements MeterBinder {
    /** Events a publisher can claim now. */
    public static final String PENDING_METRIC = "engine.outbox.backlog.pending";
    /** Seconds the oldest publishable event has waited since it became due. */
    public static final String OLDEST_AGE_SECONDS_METRIC = "engine.outbox.backlog.oldest_age_seconds";
    /** Claims older than the stale-claim threshold. */
    public static final String STALE_PUBLISHING_METRIC = "engine.outbox.backlog.stale_publishing";
    /** Minimum wait before the backlog is read again. */
    public static final long REFRESH_SECONDS = 5L;

    /** Persisted outbox rows. */
    private final OutboxEventRepository events;
    /** Time source for the due and stale comparisons. */
    private final Clock clock;
    /** Last backlog read, reused until {@link #REFRESH_SECONDS} pass. */
    private Backlog cached;
    /** Clock reading of the last backlog read. */
    private LocalDateTime readAt;

    /** Registers the backlog gauges.
     * @param registry application meter registry
     */
    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder(PENDING_METRIC, this, metrics -> metrics.backlog().pending())
                .description("Outbox events a publisher can claim now")
                .register(registry);
        Gauge.builder(OLDEST_AGE_SECONDS_METRIC, this, metrics -> metrics.backlog().oldestAgeSeconds())
                .description("Seconds the oldest publishable outbox event has waited since it became due")
                .register(registry);
        Gauge.builder(STALE_PUBLISHING_METRIC, this, metrics -> metrics.backlog().stalePublishing())
                .description("Publishing claims older than the stale-claim threshold")
                .register(registry);
    }

    private synchronized Backlog backlog() {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (cached != null && !now.isAfter(readAt.plusSeconds(REFRESH_SECONDS))) {
            return cached;
        }
        cached = new Backlog(
                events.countPublishable(now),
                events.countStalePublishingClaims(now.minusSeconds(OutboxPublisher.STALE_CLAIM_THRESHOLD_SECONDS)),
                oldestAgeSeconds(events.findOldestPublishableDueAt(now), now));
        readAt = now;
        return cached;
    }

    private static double oldestAgeSeconds(LocalDateTime dueAt, LocalDateTime now) {
        return dueAt == null ? 0 : Math.max(0L, Duration.between(dueAt, now).getSeconds());
    }

    /** One consistent read of the backlog, shared by the gauges.
     * @param pending publishable pending events
     * @param stalePublishing claims past the stale threshold
     * @param oldestAgeSeconds seconds the oldest event has waited
     */
    private record Backlog(long pending, long stalePublishing, double oldestAgeSeconds) {
    }
}

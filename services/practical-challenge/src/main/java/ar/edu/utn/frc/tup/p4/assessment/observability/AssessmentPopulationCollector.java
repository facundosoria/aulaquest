package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToDoubleFunction;
import java.util.Objects;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ar.edu.utn.frc.tup.p4.assessment.ingestion.IngestionRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Publishes one immutable aggregate. Scrapes read memory, never the database.
 * Construction registers memory-only gauge functions in the optional registry.
 */
@Component
@EnableConfigurationProperties(AssessmentPopulationProperties.class)
public class AssessmentPopulationCollector {
    /** All fields move together; failures leave both values and freshness untouched. */
    private final AtomicReference<AssessmentPopulationSnapshot> currentSample =
            new AtomicReference<>(AssessmentPopulationSnapshot.unavailable());
    /** Read-only aggregate boundary. */
    private final AssessmentPopulationQuery query;
    /** Shared liveness policy. */
    private final SessionLivenessService liveness;
    /** Collector configuration. */
    private final AssessmentPopulationProperties properties;
    /** Observation time. */
    private final Clock clock;
    /** Optional registry, never used to query persistence. */
    private final ObjectProvider<MeterRegistry> registry;

    /**
     * @param populationQuery aggregate boundary
     * @param sessionLiveness shared heartbeat cutoff
     * @param collectorProperties scheduling and overdue settings
     * @param timeSource server clock
     * @param meterRegistry optional registry
     * @param limiter rate limiter whose size is explicitly not student population
     */
    public AssessmentPopulationCollector(AssessmentPopulationQuery populationQuery,
            SessionLivenessService sessionLiveness, AssessmentPopulationProperties collectorProperties,
            Clock timeSource, ObjectProvider<MeterRegistry> meterRegistry, IngestionRateLimiter limiter) {
        this.query = populationQuery;
        this.liveness = sessionLiveness;
        this.properties = collectorProperties;
        this.clock = timeSource;
        this.registry = meterRegistry;
        registerMeters(limiter);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void registerMeters(IngestionRateLimiter limiter) {
        try {
            registry.ifAvailable(meters -> {
                gauge(meters, "assessment.sessions.active", AssessmentPopulationSnapshot::active);
                gauge(meters, "assessment.sessions.online", AssessmentPopulationSnapshot::online);
                gauge(meters, "assessment.sessions.silent", AssessmentPopulationSnapshot::silent);
                gauge(meters, "assessment.dispatch.pending", AssessmentPopulationSnapshot::pending);
                gauge(meters, "assessment.dispatch.pending.invalid.metadata", AssessmentPopulationSnapshot::invalidMetadata);
                gauge(meters, "assessment.dispatch.pending.overdue", AssessmentPopulationSnapshot::overdue);
                gauge(meters, "assessment.dispatch.oldest.age", AssessmentPopulationSnapshot::oldestAgeSeconds);
                gauge(meters, "assessment.population.last.success", AssessmentPopulationSnapshot::lastSuccessSeconds);
                Gauge.builder("assessment.ingestion.sessions.tracked", limiter, IngestionRateLimiter::trackedSessions)
                        .register(meters);
                meters.counter("assessment.population.refresh.failures", "reason", "COLLECTION_ERROR");
            });
        } catch (RuntimeException ignored) {
            // An optional exporter must not prevent startup or collection.
        }
    }

    /**
     * Runs independently of scrapes. Query failures preserve data and freshness.
     */
    @Scheduled(fixedDelayString = "${app.assessment.observability.population-interval:PT10S}",
            initialDelayString = "${app.assessment.observability.population-interval:PT10S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void refresh() {
        Instant now = clock.instant();
        try {
            currentSample.set(Objects.requireNonNull(
                    query.read(now, liveness.threshold(now), now.minus(properties.dispatchOverdueAfter()))));
        } catch (RuntimeException ignored) {
            // Freshness remains unchanged; the monitoring alert detects collection failure.
            recordFailure();
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void recordFailure() {
        try {
            registry.ifAvailable(meters -> meters.counter("assessment.population.refresh.failures",
                    "reason", "COLLECTION_ERROR").increment());
        } catch (RuntimeException ignored) {
            // A broken exporter cannot affect the next collection or the stored snapshot.
        }
    }

    /** Exposes the same immutable sample all gauges use.
     * @return current immutable sample, including its freshness
     */
    public AssessmentPopulationSnapshot snapshot() {
        return currentSample.get();
    }

    private void gauge(MeterRegistry meters, String name, ToDoubleFunction<AssessmentPopulationSnapshot> value) {
        Gauge.builder(name, currentSample, current -> value.applyAsDouble(current.get())).register(meters);
    }
}

package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository.FailedOutboxSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Outbox failure gauges, fed by one snapshot that
 * {@link ObservabilityRefresher} renews through {@link #refresh()}. A scrape
 * only reads the snapshot and never queries the database.
 *
 * <p>Series: {@code market.outbox.failed{aggregate_type}} (rows failed and
 * not retired, one per known aggregate type plus {@code OTHER}),
 * {@code market.outbox.failed.oldest_age_seconds} and the untagged counter
 * {@code market.outbox.producer_closed} (ticks the relay
 * ended because the Kafka producer was closed).</p>
 *
 * <p>With nothing to report a gauge reads 0. {@code NaN} means "no usable
 * snapshot": before the first refresh, after a failed one, stale, or with a
 * negative age. A refresh failure is logged once per outage.</p>
 */
@Component
public class OutboxFailureMetrics implements Refreshable {

    /** Failed, unretired rows per aggregate type. */
    public static final String FAILED = "market.outbox.failed";

    /** Age in seconds of the oldest failed, unretired row. */
    public static final String FAILED_OLDEST_AGE = "market.outbox.failed.oldest_age_seconds";

    /** Relay ticks ended because the Kafka producer was closed. */
    public static final String PRODUCER_CLOSED = "market.outbox.producer_closed";

    /** Bucket for failed rows of an unknown aggregate type. */
    public static final String OTHER = "OTHER";

    /** Tag of the aggregate type. */
    private static final String AGGREGATE_TAG = "aggregate_type";

    /** Known aggregate types, one series each. */
    private static final List<String> KNOWN_TYPES = List.of(
            OutboxEventEntity.AGGREGATE_ORDER, OutboxEventEntity.AGGREGATE_OFFER,
            OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, OutboxEventEntity.AGGREGATE_GOAL,
            OutboxEventEntity.AGGREGATE_AUCTION_BID, OutboxEventEntity.AGGREGATE_PARAMETER_CATALOG,
            OutboxEventEntity.AGGREGATE_AI_CREDIT_ORDER, OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED);

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxFailureMetrics.class);

    /** Outbox persistence. */
    private final OutboxEventRepository outboxEventRepository;

    /** Prometheus registry. */
    private final MeterRegistry meterRegistry;

    /** Application clock. */
    private final Clock clock;

    /** Runs the refresh queries under the configured timeout. */
    private final ObservabilityQueryRunner queryRunner;

    /** Last refresh result. */
    private final RefreshedSnapshot<Snapshot> snapshot;

    /** Limits the log to one WARN per refresh outage. */
    private final AtomicBoolean refreshFailing = new AtomicBoolean();

    /**
     * Creates the outbox failure gauges.
     *
     * @param repository outbox persistence
     * @param registry metrics registry
     * @param properties observability settings (staleness)
     * @param applicationClock application time source
     * @param runner runs each refresh under the query timeout
     */
    public OutboxFailureMetrics(OutboxEventRepository repository, MeterRegistry registry,
            ObservabilityProperties properties, Clock applicationClock, ObservabilityQueryRunner runner) {
        this.outboxEventRepository = repository;
        this.meterRegistry = registry;
        this.clock = applicationClock;
        this.queryRunner = runner;
        this.snapshot = new RefreshedSnapshot<>(applicationClock, properties);
    }

    /**
     * Registers every series, the counter at 0 included, so alert rules and
     * {@code increase()} see them from the first scrape.
     */
    @PostConstruct
    public void registerMetrics() {
        for (String type : KNOWN_TYPES) {
            registerFailed(type);
        }
        registerFailed(OTHER);
        register(FAILED_OLDEST_AGE, "Age in seconds of the oldest failed, unretired outbox row", null,
                s -> ageSeconds(s.oldestFailed()));
        meterRegistry.counter(PRODUCER_CLOSED);
    }

    private void registerFailed(String type) {
        register(FAILED, "Failed, unretired outbox rows of the aggregate type", type, s -> failedOf(s, type));
    }

    private void register(String name, String description, String aggregateType,
            Function<Snapshot, Double> value) {
        Gauge.Builder<OutboxFailureMetrics> builder = Gauge.builder(name, this, self -> self.read(value))
                .description(description).strongReference(true);
        if (aggregateType != null) {
            builder.tag(AGGREGATE_TAG, aggregateType);
        }
        builder.register(meterRegistry);
    }

    /**
     * Counts one relay tick ended because the Kafka producer was closed. A
     * handful per rollout is normal; a steady stream means the producer
     * stays closed.
     */
    public void recordProducerClosed() {
        meterRegistry.counter(PRODUCER_CLOSED).increment();
    }

    /**
     * Runs the refresh query (failed rows grouped by aggregate type) and
     * publishes the snapshot; on failure the
     * snapshot is marked failed and the gauges report {@code NaN}. The log
     * carries the simple class name of the cause only: its message can embed
     * SQL or connection details.
     */
    @Override
    public void refresh() {
        try {
            Snapshot loaded = queryRunner.call(this::load);
            snapshot.publish(loaded);
            if (refreshFailing.compareAndSet(true, false)) {
                LOGGER.info("Outbox failure metrics are available again");
            }
        } catch (RuntimeException e) {
            snapshot.fail();
            if (refreshFailing.compareAndSet(false, true)) {
                LOGGER.warn("Outbox failure metrics report NaN until the refresh recovers: error={}",
                        e.getClass().getSimpleName());
            } else {
                LOGGER.debug("Outbox failure refresh still failing: error={}", e.getClass().getSimpleName());
            }
        }
    }

    private Snapshot load() {
        List<FailedOutboxSummary> failedRows = outboxEventRepository.summarizeFailedRows();
        Map<String, Long> byType = new HashMap<>();
        Instant oldestFailed = null;
        for (FailedOutboxSummary row : failedRows) {
            byType.merge(row.getAggregateType(), row.getFailed(), Long::sum);
            Instant oldest = row.getOldestCreatedAt();
            if (oldest != null && (oldestFailed == null || oldest.isBefore(oldestFailed))) {
                oldestFailed = oldest;
            }
        }
        return new Snapshot(Map.copyOf(byType), oldestFailed);
    }

    private double read(Function<Snapshot, Double> value) {
        return snapshot.read().map(value).orElse(Double.NaN);
    }

    private static double failedOf(Snapshot snapshot, String type) {
        if (OTHER.equals(type)) {
            return snapshot.failedByType().entrySet().stream()
                    .filter(entry -> !KNOWN_TYPES.contains(entry.getKey()))
                    .mapToLong(Map.Entry::getValue).sum();
        }
        return snapshot.failedByType().getOrDefault(type, 0L);
    }

    private double ageSeconds(Instant oldest) {
        if (oldest == null) {
            return 0;
        }
        return Math.max(0, Duration.between(oldest, Instant.now(clock)).toSeconds());
    }

    /**
     * One refresh result.
     *
     * @param failedByType failed rows per aggregate type
     * @param oldestFailed created_at of the oldest failed row, or null
     */
    private record Snapshot(Map<String, Long> failedByType, Instant oldestFailed) {
    }
}

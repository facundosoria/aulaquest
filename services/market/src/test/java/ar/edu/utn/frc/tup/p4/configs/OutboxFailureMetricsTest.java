package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository.FailedOutboxSummary;
import ar.edu.utn.frc.tup.p4.support.TestClock;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link OutboxFailureMetrics}: the failed-row gauges read a snapshot that only {@link OutboxFailureMetrics#refresh()}
 * renews, on a mutable clock so staleness can be exercised.
 */
class OutboxFailureMetricsTest {

    private static final Instant T0 = Instant.parse("2026-10-01T12:00:00Z");
    private static final String GOAL = "GOAL";

    private OutboxEventRepository repository;
    private SimpleMeterRegistry registry;
    private TestClock clock;
    private OutboxFailureMetrics metrics;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        repository = mock(OutboxEventRepository.class);
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(mock(TransactionStatus.class));
        ObservabilityProperties properties = new ObservabilityProperties();
        clock = new TestClock(T0);
        registry = new SimpleMeterRegistry();
        metrics = new OutboxFailureMetrics(repository, registry, properties, clock,
                new ObservabilityQueryRunner(manager, properties));
        metrics.registerMetrics();
        Logger logger = (Logger) LoggerFactory.getLogger(OutboxFailureMetrics.class);
        logger.setLevel(Level.DEBUG);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detachLogs() {
        ((Logger) LoggerFactory.getLogger(OutboxFailureMetrics.class)).detachAppender(logs);
    }

    private static FailedOutboxSummary failed(String aggregateType, long count, Instant oldest) {
        return new FailedOutboxSummary() {
            @Override
            public String getAggregateType() {
                return aggregateType;
            }

            @Override
            public long getFailed() {
                return count;
            }

            @Override
            public Instant getOldestCreatedAt() {
                return oldest;
            }
        };
    }

    private double failedGauge(String aggregateType) {
        Gauge gauge = registry.find("market.outbox.failed").tag("aggregate_type", aggregateType).gauge();
        assertThat(gauge).as("gauge for " + aggregateType).isNotNull();
        return gauge.value();
    }

    private double failedAge() {
        return registry.get("market.outbox.failed.oldest_age_seconds").gauge().value();
    }

    private void givenFailedRows() {
        when(repository.summarizeFailedRows()).thenReturn(List.of(
                failed(GOAL, 3, T0.minusSeconds(600)),
                failed("ORDER", 1, T0.minusSeconds(900)),
                failed("LEGACY_TYPE", 2, T0.minusSeconds(100)),
                failed("OTHER_LEGACY_TYPE", 1, T0.minusSeconds(50))));
    }

    @Test
    @DisplayName("gauges: counts per aggregate type, unknown types summed into OTHER, the oldest age over all groups")
    void refresh_shouldPublishCountsAndAges() {
        givenFailedRows();

        metrics.refresh();

        assertThat(failedGauge(GOAL)).isEqualTo(3.0);
        assertThat(failedGauge("ORDER")).isEqualTo(1.0);
        assertThat(failedGauge("OTHER")).isEqualTo(3.0);
        assertThat(failedGauge("OFFER")).isZero();
        assertThat(failedGauge("GOAL_CONTRIBUTION")).isZero();
        assertThat(failedGauge("AUCTION_BID")).isZero();
        assertThat(failedGauge("PARAMETER_CATALOG")).isZero();
        assertThat(failedGauge("AI_CREDIT_ORDER")).isZero();
        assertThat(failedGauge("RESOURCE_CHANGED")).isZero();
        assertThat(failedAge()).isEqualTo(900.0);
    }

    @Test
    @DisplayName("gauges: every aggregate type and the OTHER bucket exist as series (9 in total)")
    void registerMetrics_shouldRegisterOneFailedSeriesPerAggregateTypeAndOther() {
        assertThat(registry.find("market.outbox.failed").gauges()).hasSize(9);
        assertThat(registry.find("market.outbox.failed.oldest_age_seconds").gauges()).hasSize(1);
    }

    @Test
    @DisplayName("gauges: no failed row reports 0, not NaN")
    void refresh_shouldReportZero_whenThereAreNoRows() {
        when(repository.summarizeFailedRows()).thenReturn(List.of());

        metrics.refresh();

        assertThat(failedGauge(GOAL)).isZero();
        assertThat(failedGauge("OTHER")).isZero();
        assertThat(failedAge()).isZero();
    }

    @Test
    @DisplayName("gauges: before the first refresh they report NaN")
    void gauges_shouldBeNaN_beforeTheFirstRefresh() {
        assertThat(failedGauge(GOAL)).isNaN();
        assertThat(failedAge()).isNaN();
    }

    @Test
    @DisplayName("scrape: reading the gauges never calls the repository")
    void gauges_shouldNeverQueryTheRepository_onRead() {
        givenFailedRows();
        metrics.refresh();

        for (int scrape = 0; scrape < 5; scrape++) {
            failedGauge(GOAL);
            failedAge();
        }

        verify(repository, times(1)).summarizeFailedRows();
        verifyNoMoreInteractions(repository);
    }

    @Test
    @DisplayName("refresh: runs exactly one query")
    void refresh_shouldRunExactlyOneQuery() {
        givenFailedRows();

        metrics.refresh();
        metrics.refresh();

        verify(repository, times(2)).summarizeFailedRows();
        verifyNoMoreInteractions(repository);
    }

    @Test
    @DisplayName("ages: computed when the gauge is read, from the minimum instant of the snapshot")
    void gauges_shouldComputeAgesAtReadTime() {
        givenFailedRows();
        metrics.refresh();

        clock.advance(Duration.ofSeconds(30));

        assertThat(failedAge()).isEqualTo(930.0);
        assertThat(failedGauge(GOAL)).isEqualTo(3.0);
    }

    @Test
    @DisplayName("staleness: a snapshot older than market.observability.staleness reports NaN, a refresh heals it")
    void gauges_shouldBeNaN_whenSnapshotIsStale() {
        givenFailedRows();
        metrics.refresh();

        clock.advance(Duration.ofSeconds(45));
        assertThat(failedGauge(GOAL)).as("at exactly the staleness it is still readable").isEqualTo(3.0);
        clock.advance(Duration.ofSeconds(1));
        assertThat(failedGauge(GOAL)).isNaN();
        assertThat(failedAge()).isNaN();

        metrics.refresh();
        assertThat(failedGauge(GOAL)).isEqualTo(3.0);
    }

    @Test
    @DisplayName("negative age: a clock stepped back behind the snapshot is treated as stale")
    void gauges_shouldBeNaN_whenTheClockWentBack() {
        givenFailedRows();
        metrics.refresh();

        clock.advance(Duration.ofSeconds(-1));

        assertThat(failedGauge(GOAL)).isNaN();
    }

    @Test
    @DisplayName("failed refresh: NaN until a refresh succeeds, one WARN per outage and one INFO on recovery")
    void refresh_shouldReportNaNAndLogOncePerOutage_whenTheQueryFails() {
        givenFailedRows();
        metrics.refresh();
        when(repository.summarizeFailedRows()).thenThrow(new IllegalStateException("db password=secret"));

        metrics.refresh();
        metrics.refresh();
        metrics.refresh();

        assertThat(failedGauge(GOAL)).isNaN();
        assertThat(logs.list).filteredOn(e -> e.getLevel() == Level.WARN).hasSize(1);
        assertThat(logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList())
                .noneMatch(message -> message.contains("secret"));

        reset(repository);
        givenFailedRows();
        metrics.refresh();

        assertThat(failedGauge(GOAL)).isEqualTo(3.0);
        assertThat(logs.list).filteredOn(e -> e.getLevel() == Level.INFO).hasSize(1);
    }

    @Test
    @DisplayName("producer closed counter: pre-registered at 0, untagged, incremented per call")
    void producerClosed_shouldBePreRegisteredAndCount() {
        Counter counter = registry.get("market.outbox.producer_closed").counter();
        assertThat(counter.count()).isZero();
        assertThat(counter.getId().getTags()).isEmpty();

        metrics.recordProducerClosed();
        metrics.recordProducerClosed();
        metrics.recordProducerClosed();

        assertThat(counter.count()).isEqualTo(3.0);
    }
}

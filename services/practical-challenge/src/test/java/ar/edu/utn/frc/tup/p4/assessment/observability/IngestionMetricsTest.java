package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import tools.jackson.databind.node.JsonNodeFactory;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentAppendResult;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentBatchReceipt;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionFailure;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class IngestionMetricsTest {
    /** Per-test registry for observing bounded meter values. */
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    /** Instrumentation under test. */
    private final IngestionMetrics metrics = new IngestionMetrics(provider(registry));

    @Test
    void countsNewEvidenceOnceAndDuplicatesWithoutNewEventsOrDistributions() {
        AssessmentBatch batch = batch("HEARTBEAT", "arbitrary/session/private");
        metrics.appended(result(true, -1500), batch);
        metrics.appended(result(false, -1500), batch);
        assertThat(outcome("accepted", "NONE")).isEqualTo(1);
        assertThat(outcome("duplicate", "NONE")).isEqualTo(1);
        assertThat(registry.counter("assessment.ingestion.events.stored", "event_type", "HEARTBEAT").count()).isEqualTo(1);
        assertThat(registry.counter("assessment.ingestion.events.stored", "event_type", "OTHER").count()).isEqualTo(1);
        assertThat(registry.find("assessment.ingestion.events.stored").tag("event_type", "arbitrary/session/private")
                .counter()).isNull();
        assertThat(registry.get("assessment.ingestion.batch.size").summary().count()).isEqualTo(1);
        assertThat(registry.get("assessment.ingestion.batch.size").summary().totalAmount()).isEqualTo(2);
        assertThat(registry.get("assessment.ingestion.clock.skew.absolute").summary().totalAmount()).isEqualTo(1.5);
    }

    @Test
    void preservesExactlyOneOutcomeForEveryClosedRejectionAndInternalFailure() {
        for (AssessmentIngestionFailure reason : AssessmentIngestionFailure.values()) {
            metrics.rejected(reason);
            assertThat(outcome("rejected", reason.name())).isEqualTo(1);
        }
        metrics.rateLimited();
        metrics.failed();
        metrics.signalFailed();
        metrics.duration(Duration.ofMillis(30).toNanos());
        assertThat(outcome("rejected", "RATE_LIMITED")).isEqualTo(1);
        assertThat(outcome("error", "INTERNAL_ERROR")).isEqualTo(1);
        assertThat(registry.get("assessment.ingestion.signal.failures").counter().count()).isEqualTo(1);
        assertThat(registry.get("assessment.ingestion.duration").timer().count()).isEqualTo(1);
        assertThat(registry.find("assessment.ingestion.batches").counters()).allSatisfy(counter ->
                assertThat(counter.getId().getTags().stream().map(tag -> tag.getKey()).collect(Collectors.toSet()))
                        .isEqualTo(Set.of("outcome", "reason")));
    }

    @Test
    void waitsForOutermostCommitAndDoesNotCountRolledBackDurableEvidence() {
        DriverManagerDataSource source = new DriverManagerDataSource("jdbc:h2:mem:ingestion-metrics;DB_CLOSE_DELAY=-1", "sa", "");
        TransactionTemplate outer = new TransactionTemplate(new DataSourceTransactionManager(source));
        TransactionTemplate inner = new TransactionTemplate(new DataSourceTransactionManager(source));
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE IF NOT EXISTS durable_events (id INT)");
        jdbc.update("DELETE FROM durable_events");
        outer.executeWithoutResult(status -> {
            inner.executeWithoutResult(nested -> {
                jdbc.update("INSERT INTO durable_events VALUES (1)");
                metrics.appended(result(true, 0), batch("HEARTBEAT"));
            });
            assertThat(outcome("accepted", "NONE")).isZero();
        });
        assertThat(outcome("accepted", "NONE")).isEqualTo(1);
        outer.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO durable_events VALUES (2)");
            metrics.appended(result(true, 0), batch("HEARTBEAT"));
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM durable_events", Long.class)).isEqualTo(1);
        assertThat(outcome("accepted", "NONE")).isEqualTo(1);
        assertThat(outcome("error", "ROLLBACK")).isEqualTo(1);
        assertThat(registry.counter("assessment.ingestion.events.stored", "event_type", "HEARTBEAT").count()).isEqualTo(1);
    }

    @Test
    void countsAnUnknownTransactionCompletionAsAnErrorNotAsDurableEvidence() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            metrics.appended(result(true, 0), batch("HEARTBEAT"));
            TransactionSynchronizationManager.getSynchronizations().forEach(
                    synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_UNKNOWN));
        } finally {
            TransactionSynchronizationManager.clear();
        }
        assertThat(outcome("error", "TRANSACTION_UNKNOWN")).isEqualTo(1);
        assertThat(outcome("accepted", "NONE")).isZero();
    }

    @Test
    void neverClaimsDurabilityForAnActiveTransactionWithoutCompletionNotifications() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            metrics.appended(result(true, 0), batch("HEARTBEAT"));
        } finally {
            TransactionSynchronizationManager.clear();
        }
        assertThat(outcome("error", "TRANSACTION_UNKNOWN")).isEqualTo(1);
        assertThat(outcome("accepted", "NONE")).isZero();
    }

    @Test
    void countsThePreviewWindowEventsUnderTheirOwnTypeInsteadOfOther() {
        metrics.appended(result(true, 0), batch("PREVIEW_WINDOW_OPENED", "PREVIEW_WINDOW_CLOSED", "DEVTOOLS_OPENED",
                "DEVTOOLS_CLOSED", "BROWSER_CONSOLE_SUMMARY", "BROWSER_CONSOLE_LOG", "DEVTOOLS_CONSOLE_COMMAND",
                "APP_QUIT"));
        for (String type : new String[] {"PREVIEW_WINDOW_OPENED", "PREVIEW_WINDOW_CLOSED", "DEVTOOLS_OPENED",
            "DEVTOOLS_CLOSED", "BROWSER_CONSOLE_SUMMARY", "BROWSER_CONSOLE_LOG", "DEVTOOLS_CONSOLE_COMMAND",
            "APP_QUIT"}) {
            assertThat(registry.counter("assessment.ingestion.events.stored", "event_type", type).count())
                    .as(type).isEqualTo(1);
        }
        assertThat(registry.counter("assessment.ingestion.events.stored", "event_type", "OTHER").count())
                .isZero();
    }

    @Test
    void actualPrometheusScrapeHasExplicitSloBucketsStableTagKeysAndBoundedSeries() {
        PrometheusMeterRegistry prometheus = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            IngestionMetrics exported = new IngestionMetrics(provider(prometheus));
            exported.appended(result(true, 500), batch("HEARTBEAT"));
            exported.duration(Duration.ofMillis(30).toNanos());
            String scrape = prometheus.scrape();
            assertThat(scrape).contains("assessment_ingestion_batches_total{outcome=\"accepted\",reason=\"NONE\"} 1.0");
            assertThat(scrape).contains("assessment_ingestion_events_stored_total{event_type=\"HEARTBEAT\"} 1.0");
            assertThat(scrape).contains("assessment_ingestion_batch_size_events_count 1");
            assertThat(scrape).contains("assessment_ingestion_clock_skew_absolute_seconds_count 1");
            assertThat(scrape).contains("assessment_ingestion_duration_seconds_bucket{le=\"0.01\"}");
            assertThat(scrape).contains("assessment_ingestion_duration_seconds_bucket{le=\"5.0\"}");
            assertThat(scrape).contains("assessment_ingestion_duration_seconds_bucket{le=\"+Inf\"}");
            assertThat(scrape.lines().filter(line -> line.startsWith("assessment_ingestion_duration_seconds_bucket")))
                    .hasSize(10);
            assertThat(scrape.lines().filter(line -> !line.startsWith("#") && !line.isBlank()).count()).isLessThanOrEqualTo(500);
            assertThat(prometheus.getMeters()).allSatisfy(meter -> assertThat(meter.getId().getTags())
                    .noneSatisfy(tag -> assertThat(tag.getKey()).isIn("session", "attempt", "student", "job")));
        } finally {
            prometheus.close();
        }
    }

    @Test
    void optionalAndBrokenRegistryNeverChangeServiceOrTransactionOutcomes() {
        IngestionMetrics absent = new IngestionMetrics(new StaticListableBeanFactory().getBeanProvider(MeterRegistry.class));
        @SuppressWarnings("unchecked")
        ObjectProvider<MeterRegistry> broken = mock(ObjectProvider.class);
        doThrow(new IllegalStateException("exporter unavailable")).when(broken).ifAvailable(any());
        IngestionMetrics failing = new IngestionMetrics(broken);
        for (IngestionMetrics target : List.of(absent, failing)) {
            assertThatCode(() -> {
                target.appended(result(true, 0), batch("HEARTBEAT"));
                target.rejected(AssessmentIngestionFailure.CHAIN_BREAK);
                target.rateLimited();
                target.failed();
                target.signalFailed();
                target.duration(1);
            }).doesNotThrowAnyException();
        }
    }

    private double outcome(String outcome, String reason) {
        return registry.counter("assessment.ingestion.batches", "outcome", outcome, "reason", reason).count();
    }

    private AssessmentAppendResult result(boolean inserted, long skewMs) {
        return new AssessmentAppendResult(new AssessmentBatchReceipt(UUID.randomUUID(), UUID.randomUUID(), 1, 1, 2,
                Instant.EPOCH, "hash", List.of(), "ACTIVE", 20, skewMs), inserted,
                inserted ? AssessmentAppendResult.Placement.CONTIGUOUS : null);
    }

    private AssessmentBatch batch(String... types) {
        List<ClientEventEnvelope> events = java.util.Arrays.stream(types).map(type -> new ClientEventEnvelope(
                UUID.randomUUID(), UUID.randomUUID(), AssessmentStream.CLIENT, 1, "2026-10-14T12:00:00.000Z", type, 1,
                JsonNodeFactory.instance.objectNode(), "0".repeat(64), "0".repeat(64), "0".repeat(64),
                AssessmentEventSource.AGENT)).toList();
        return new AssessmentBatch(UUID.randomUUID(), UUID.randomUUID(), null, 1, events.size(), events,
                null, null, null, null, null, null);
    }

    private ObjectProvider<MeterRegistry> provider(MeterRegistry meters) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", meters);
        return beans.getBeanProvider(MeterRegistry.class);
    }
}

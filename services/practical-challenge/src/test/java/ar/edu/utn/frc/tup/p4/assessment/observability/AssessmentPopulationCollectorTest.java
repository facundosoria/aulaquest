package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionProperties;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.IngestionRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionMetrics;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

class AssessmentPopulationCollectorTest {
    /** Deterministic collection time. */
    private static final Instant NOW = Instant.parse("2026-10-14T12:00:00Z");
    /** Collector clock shared by the rate-limiter fixture. */
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    /** Aggregate boundary whose calls must never originate from scraping. */
    private final AssessmentPopulationQuery query = mock(AssessmentPopulationQuery.class);
    /** Per-test registry. */
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    /** Rate-limiter occupancy fixture, distinct from session population. */
    private final IngestionRateLimiter limiter = new IngestionRateLimiter(
            new AssessmentIngestionProperties(1_048_576, 500, 262_144), CLOCK);

    @Test
    void startsUnavailableAndPublishesAllFieldsTogetherUsingTheSharedHeartbeatCutoff() {
        AssessmentPopulationCollector collector = collector(provider(registry));
        assertThat(collector.snapshot().active()).isNaN();
        assertThat(registry.get("assessment.sessions.online").gauge().value()).isNaN();
        assertThat(registry.get("assessment.dispatch.oldest.age").gauge().value()).isNaN();
        assertThat(registry.get("assessment.population.last.success").gauge().value()).isZero();
        verifyNoInteractions(query);

        AssessmentPopulationSnapshot sample = new AssessmentPopulationSnapshot(10, 4, 7, 6, 1, 3, 900, NOW.getEpochSecond());
        when(query.read(NOW, NOW.minusSeconds(90), NOW.minusSeconds(600))).thenReturn(sample);
        collector.refresh();
        assertThat(collector.snapshot()).isSameAs(sample);
        assertThat(registry.get("assessment.sessions.active").gauge().value()).isEqualTo(10);
        assertThat(registry.get("assessment.sessions.online").gauge().value()).isEqualTo(4);
        assertThat(registry.get("assessment.sessions.silent").gauge().value()).isEqualTo(7);
        assertThat(registry.get("assessment.dispatch.pending").gauge().value()).isEqualTo(6);
        assertThat(registry.get("assessment.dispatch.pending.invalid.metadata").gauge().value()).isEqualTo(1);
        assertThat(registry.get("assessment.dispatch.pending.overdue").gauge().value()).isEqualTo(3);
        assertThat(registry.get("assessment.dispatch.oldest.age").gauge().value()).isEqualTo(900);
        assertThat(registry.get("assessment.population.last.success").gauge().value()).isEqualTo(NOW.getEpochSecond());
        verify(query).read(NOW, NOW.minusSeconds(90), NOW.minusSeconds(600));
        verifyNoMoreInteractions(query);
    }

    @Test
    void collectionFailurePreservesStaleValuesAndFreshnessAndCanRecover() {
        AssessmentPopulationCollector collector = collector(provider(registry));
        AssessmentPopulationSnapshot sample = new AssessmentPopulationSnapshot(2, 1, 1, 0, 0, 0, 0, 123);
        when(query.read(any(), any(), any())).thenThrow(new IllegalStateException("DB unavailable"))
                .thenReturn(sample).thenThrow(new IllegalStateException("DB unavailable"));
        collector.refresh();
        assertThat(collector.snapshot().active()).isNaN();
        assertThat(collector.snapshot().lastSuccessSeconds()).isZero();
        collector.refresh();
        collector.refresh();
        assertThat(collector.snapshot()).isSameAs(sample);
        assertThat(registry.get("assessment.population.last.success").gauge().value()).isEqualTo(123);
        assertThat(registry.get("assessment.population.refresh.failures").counter().count()).isEqualTo(2);
    }

    @Test
    void repeatedRealScrapesNeverReadTheDatabaseAndCombinedSeriesFitTheBudget() {
        PrometheusMeterRegistry prometheus = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            new IngestionMetrics(provider(prometheus));
            SessionMetrics sessions = new SessionMetrics(provider(prometheus));
            sessions.sweepFailed("deadline-dispatch");
            AssessmentPopulationCollector collector = collector(provider(prometheus));
            limiter.acquire("private-session-must-not-be-a-label");
            for (int index = 0; index < 3; index++) {
                String scrape = prometheus.scrape();
                assertThat(scrape).contains("assessment_sessions_active NaN");
                assertThat(scrape).contains("assessment_dispatch_pending NaN");
                assertThat(scrape).contains("assessment_dispatch_pending_invalid_metadata NaN");
                assertThat(scrape).contains("assessment_dispatch_oldest_age NaN");
                assertThat(scrape).contains("assessment_population_last_success 0.0");
                assertThat(scrape).contains("assessment_ingestion_sessions_tracked 1.0");
                assertThat(scrape).doesNotContain("private-session");
                assertThat(scrape).contains("assessment_session_sweep_failures_total{job=\"deadline-dispatch\"} 1.0");
                assertThat(scrape.lines().filter(line -> !line.isBlank() && !line.startsWith("#")).count())
                        .isLessThanOrEqualTo(500);
            }
            assertThat(collector.snapshot().pending()).isNaN();
            verifyNoInteractions(query);
        } finally {
            prometheus.close();
        }
    }

    @Test
    void worksWithoutAnExporterAndPreservesThePreviousSampleOnANullResult() {
        AssessmentPopulationCollector collector = collector(new StaticListableBeanFactory().getBeanProvider(MeterRegistry.class));
        assertThatCode(collector::refresh).doesNotThrowAnyException();
        assertThat(collector.snapshot().active()).isNaN();
    }

    @Test
    void aBrokenExporterDoesNotInterruptStartupOrFailureHandling() {
        @SuppressWarnings("unchecked")
        ObjectProvider<MeterRegistry> broken = mock(ObjectProvider.class);
        doThrow(new IllegalStateException("exporter failed")).when(broken).ifAvailable(any());
        AssessmentPopulationCollector collector = collector(broken);
        when(query.read(any(), any(), any())).thenThrow(new IllegalStateException("DB failed"));
        assertThatCode(collector::refresh).doesNotThrowAnyException();
        assertThat(collector.snapshot().lastSuccessSeconds()).isZero();
    }

    private AssessmentPopulationCollector collector(ObjectProvider<MeterRegistry> meters) {
        return new AssessmentPopulationCollector(query, liveness(),
                new AssessmentPopulationProperties(Duration.ofSeconds(10), Duration.ofMinutes(10)), CLOCK, meters, limiter);
    }

    private SessionLivenessService liveness() {
        AssessmentProperties properties = new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:TEST",
                10, Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 30,
                        Duration.ofMinutes(2), Set.of(1),
                        new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), "X-Forwarded-For")));
        return new SessionLivenessService(null, null, properties);
    }

    private ObjectProvider<MeterRegistry> provider(MeterRegistry meters) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", meters);
        return beans.getBeanProvider(MeterRegistry.class);
    }
}

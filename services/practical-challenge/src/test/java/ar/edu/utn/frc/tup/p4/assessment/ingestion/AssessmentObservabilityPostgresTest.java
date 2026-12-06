package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.observability.AssessmentPopulationSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.observability.IngestionMetrics;
import ar.edu.utn.frc.tup.p4.assessment.observability.JdbcAssessmentPopulationQuery;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/** Real append and outer transaction completion, not a mocked receipt-based insertion guess. */
@Testcontainers(disabledWithoutDocker = true)
class AssessmentObservabilityPostgresTest {
    /** Real PostgreSQL instance migrated with the application schema. */
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AssessmentObservabilityPostgresTest.class);
    /** Migrated database access. */
    private static JdbcTemplate jdbc;
    /** Shared resource transaction boundary, including caller-owned outer transactions. */
    private static TransactionTemplate transactions;
    /** Fresh operational counters for each scenario. */
    private SimpleMeterRegistry registry;
    /** Liveness boundary used to simulate failure after append. */
    private SessionLivenessService liveness;
    /** Actual ingestion service backed by the JDBC append adapter. */
    private AssessmentBatchIngestionService service;
    /** Authenticated identity of the paired fixture session. */
    private AuthenticatedAssessmentSession session;
    /** Signed client evidence submitted by the fixture. */
    private AssessmentBatch batch;

    @BeforeAll
    static void migrate() {
        AssessmentIngestionPostgresSupport.Harness harness = AssessmentIngestionPostgresSupport.migrate(POSTGRES);
        jdbc = harness.jdbc();
        transactions = harness.transactions();
    }

    @BeforeEach
    void pairedSession() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        UUID id = AssessmentIngestionPostgresSupport.pairedSession(jdbc, key);
        session = new AuthenticatedAssessmentSession(id, key.keyId(), key.spkiPublicKeyBase64());
        batch = AssessmentBatchFixtures.batch(key, id, UUID.randomUUID(), 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        registry = new SimpleMeterRegistry();
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", registry);
        liveness = mock(SessionLivenessService.class);
        AssessmentIngestionProperties properties = new AssessmentIngestionProperties(1_048_576, 500, 262_144);
        service = new AssessmentBatchIngestionService(
                new JdbcAssessmentBatchAppendAdapter(jdbc, transactions, Duration.ofMinutes(10)), properties,
                new IngestionRateLimiter(properties, Clock.systemUTC()), mock(AssessmentRejectionEvidencePort.class),
                liveness, Clock.systemUTC(), new IngestionMetrics(beans.getBeanProvider(MeterRegistry.class)));
    }

    @AfterEach
    void reset() {
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbc);
        registry.close();
    }

    @Test
    void waitsForOuterCommitThenCountsAnExactRetryWithoutNewEvents() {
        transactions.executeWithoutResult(status -> {
            service.ingest(session, batch);
            assertThat(outcome("accepted", "NONE")).isZero();
            assertThat(storedEvents()).isZero();
        });
        assertThat(outcome("accepted", "NONE")).isEqualTo(1);
        assertThat(storedEvents()).isEqualTo(2);
        service.ingest(session, batch);
        assertThat(outcome("duplicate", "NONE")).isEqualTo(1);
        assertThat(storedEvents()).isEqualTo(2);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void outerRollbackNeverClaimsNewDurableEventsOrAcceptedBatches() {
        transactions.executeWithoutResult(status -> {
            service.ingest(session, batch);
            status.setRollbackOnly();
        });
        assertThat(rows()).isZero();
        assertThat(storedEvents()).isZero();
        assertThat(outcome("accepted", "NONE")).isZero();
        assertThat(outcome("error", "ROLLBACK")).isEqualTo(1);
    }

    @Test
    void livenessFailureAfterAppendCommitDoesNotRewriteTheAppendOutcome() {
        doThrow(new IllegalStateException("signal failed")).when(liveness).recordSignal(any(), any());
        assertThatThrownBy(() -> service.ingest(session, batch)).isInstanceOf(IllegalStateException.class);
        assertThat(rows()).isEqualTo(2);
        assertThat(outcome("accepted", "NONE")).isEqualTo(1);
        assertThat(outcome("error", "INTERNAL_ERROR")).isZero();
        assertThatThrownBy(() -> service.ingest(session, batch)).isInstanceOf(IllegalStateException.class);
        assertThat(outcome("duplicate", "NONE")).isEqualTo(1);
        assertThat(storedEvents()).isEqualTo(2);
        assertThat(registry.get("assessment.ingestion.signal.failures").counter().count()).isEqualTo(2);
    }

    @Test
    void livenessFailureInAnOuterTransactionRollsBackBothEvidenceAndAcceptedMetrics() {
        doThrow(new IllegalStateException("signal failed")).when(liveness).recordSignal(any(), any());
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> service.ingest(session, batch)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(rows()).isZero();
        assertThat(storedEvents()).isZero();
        assertThat(outcome("accepted", "NONE")).isZero();
        assertThat(outcome("error", "ROLLBACK")).isEqualTo(1);
    }

    @Test
    void aggregateStatementRunsAgainstTheActualMigratedPostgresSchema() {
        Instant now = Instant.now();
        jdbc.update("UPDATE assessment_sessions SET created_at = ?, last_signal_at = NULL, liveness = 'OFFLINE'",
                java.sql.Timestamp.from(now.minusSeconds(120)));
        AssessmentPopulationSnapshot sample = new JdbcAssessmentPopulationQuery(jdbc)
                .read(now, now.minusSeconds(60), now.minusSeconds(600));
        assertThat(sample.active()).isEqualTo(1);
        assertThat(sample.online()).isZero();
        assertThat(sample.silent()).isEqualTo(1);
        assertThat(sample.pending()).isZero();
        assertThat(sample.oldestAgeSeconds()).isZero();
    }

    private double outcome(String outcome, String reason) {
        return registry.counter("assessment.ingestion.batches", "outcome", outcome, "reason", reason).count();
    }

    private double storedEvents() {
        return registry.find("assessment.ingestion.events.stored").counters().stream().mapToDouble(counter -> counter.count()).sum();
    }

    private long rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM assessment_events WHERE stream = 'CLIENT'", Long.class);
    }
}

package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapCause;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PostgreSQL tests of the append-only gap tables (V16) and their JDBC adapter. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcGapRepositoryAdapterPostgresTest {

    private static final Instant DETECTED_AT = Instant.parse("2026-10-05T12:00:00Z");

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcGapRepositoryAdapterPostgresTest.class);

    private static JdbcTemplate jdbcTemplate;
    private JdbcGapRepositoryAdapter adapter;
    private UUID sessionId;

    @BeforeAll
    static void migratePostgres() {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void insertSession() {
        adapter = new JdbcGapRepositoryAdapter(jdbcTemplate);
        sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, null, 0);
    }

    @Test
    @DisplayName("A sequence gap is recorded once and starts UNEXPLAINED")
    void recordsASequenceGapOnceAndDerivesUnexplained() {
        AssessmentGap gap = AssessmentGap.sequence(sessionId, new SeqRange(21, 24), DETECTED_AT);

        boolean first = adapter.recordIfAbsent(gap);
        boolean repeated = adapter.recordIfAbsent(
                AssessmentGap.sequence(sessionId, new SeqRange(21, 24), DETECTED_AT.plusSeconds(30)));

        assertThat(first).isTrue();
        assertThat(repeated).isFalse();
        List<TrackedGap> gaps = adapter.findBySession(sessionId);
        assertThat(gaps).singleElement().satisfies(tracked -> {
            assertThat(tracked.gap()).isEqualTo(gap);
            assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED);
        });
    }

    @Test
    @DisplayName("A heartbeat silence is recorded once per last signal and keeps its interval")
    void recordsAHeartbeatGapOncePerSilence() {
        Instant lastSignal = Instant.parse("2026-10-05T11:58:00Z");
        AssessmentGap gap = AssessmentGap.heartbeat(sessionId,
                new SilenceInterval(lastSignal, lastSignal.plusSeconds(60)), DETECTED_AT);

        assertThat(adapter.recordIfAbsent(gap)).isTrue();
        assertThat(adapter.recordIfAbsent(AssessmentGap.heartbeat(sessionId,
                new SilenceInterval(lastSignal, lastSignal.plusSeconds(90)), DETECTED_AT))).isFalse();

        AssessmentGap stored = adapter.findById(gap.id()).orElseThrow();
        assertThat(stored.kind()).isEqualTo(GapKind.HEARTBEAT_GAP);
        assertThat(stored.cause()).isEqualTo(GapCause.HEARTBEAT_SILENCE);
        assertThat(stored.silence()).isEqualTo(gap.silence());
        assertThat(stored.seqRange()).isNull();
    }

    @Test
    @DisplayName("A RECOVERED reconciliation reconciles the gap without erasing it")
    void recoveredReconciliationKeepsTheOriginalGap() {
        AssessmentGap gap = AssessmentGap.sequence(sessionId, new SeqRange(21, 24), DETECTED_AT);
        adapter.recordIfAbsent(gap);
        GapReconciliation recovered = GapReconciliation.of(gap.id(), UUID.randomUUID(),
                ReconciliationOutcome.RECOVERED, new SeqRange(21, 24), DETECTED_AT.plusSeconds(60));

        GapReconciliation stored = adapter.appendReconciliation(recovered);

        assertThat(stored).isEqualTo(recovered);
        assertThat(adapter.findReconciliations(gap.id())).containsExactly(recovered);
        assertThat(adapter.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.RECONCILED));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM assessment_gaps WHERE gap_id = ?",
                Integer.class, gap.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("PARTIAL and REJECTED_ALTERED reconciliations leave the gap UNEXPLAINED")
    void partialOrAlteredReconciliationsKeepTheGapUnexplained() {
        AssessmentGap gap = AssessmentGap.sequence(sessionId, new SeqRange(21, 24), DETECTED_AT);
        adapter.recordIfAbsent(gap);

        adapter.appendReconciliation(GapReconciliation.of(gap.id(), UUID.randomUUID(),
                ReconciliationOutcome.PARTIAL, new SeqRange(21, 22), DETECTED_AT.plusSeconds(10)));
        adapter.appendReconciliation(GapReconciliation.of(gap.id(), UUID.randomUUID(),
                ReconciliationOutcome.REJECTED_ALTERED, null, DETECTED_AT.plusSeconds(20)));

        assertThat(adapter.findReconciliations(gap.id())).extracting(GapReconciliation::outcome)
                .containsExactly(ReconciliationOutcome.PARTIAL, ReconciliationOutcome.REJECTED_ALTERED);
        assertThat(adapter.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED));
    }

    @Test
    @DisplayName("Re-sending the same batch for a gap returns the first reconciliation")
    void sameBatchReconciliationIsIdempotent() {
        AssessmentGap gap = AssessmentGap.sequence(sessionId, new SeqRange(5, 5), DETECTED_AT);
        adapter.recordIfAbsent(gap);
        UUID batchId = UUID.randomUUID();
        GapReconciliation first = GapReconciliation.of(gap.id(), batchId, ReconciliationOutcome.PARTIAL,
                new SeqRange(5, 5), DETECTED_AT.plusSeconds(1));

        adapter.appendReconciliation(first);
        GapReconciliation second = adapter.appendReconciliation(GapReconciliation.of(gap.id(), batchId,
                ReconciliationOutcome.RECOVERED, new SeqRange(5, 5), DETECTED_AT.plusSeconds(2)));

        assertThat(second).isEqualTo(first);
        assertThat(adapter.findReconciliations(gap.id())).containsExactly(first);
    }

    @Test
    @DisplayName("PostgreSQL rejects updates and deletes of gaps and reconciliations")
    void postgresRejectsGapMutations() {
        AssessmentGap gap = AssessmentGap.sequence(sessionId, new SeqRange(21, 24), DETECTED_AT);
        adapter.recordIfAbsent(gap);
        adapter.appendReconciliation(GapReconciliation.of(gap.id(), UUID.randomUUID(),
                ReconciliationOutcome.RECOVERED, new SeqRange(21, 24), DETECTED_AT));

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE assessment_gaps SET to_seq = 30 WHERE gap_id = ?", gap.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM assessment_gaps WHERE gap_id = ?", gap.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE assessment_gap_reconciliations SET outcome = 'PARTIAL' WHERE gap_id = ?", gap.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM assessment_gap_reconciliations WHERE gap_id = ?", gap.id()))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("Unknown gaps are reported as absent")
    void unknownGapIsAbsent() {
        assertThat(adapter.findById(UUID.randomUUID())).isEmpty();
        assertThat(adapter.findBySession(UUID.randomUUID())).isEmpty();
    }
}

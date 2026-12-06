package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V60 on real PostgreSQL: the table, its CHECKs and foreign key, the sandbox uniqueness and the
 * JDBC round trip of a re-correction, including the lost-result rule.
 */
@SpringJUnitConfig(AttemptRegradePostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class AttemptRegradePostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptRegradePostgresTest.class);

    private static final String ATTEMPT = "attempt-regrade-pg";
    private static final String SHA = "e".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private AttemptRegradeRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID review;

    @BeforeEach
    void publishedReview() {
        review = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_code_reviews (review_id, attempt_id, submission_sha, reviewer_id, state,"
                + " created_at, updated_at, published_at) VALUES (?, ?, ?, 'professor-1', 'PUBLISHED', now(), now(),"
                + " now())", review, ATTEMPT, SHA);
    }

    @Test
    void migrationCreatesTheTableWithItsSandboxIndex() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_regrades') IS NOT NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'attempt_regrades'"
                + " AND indexname = 'ux_attempt_regrades_sandbox_execution'", Integer.class)).isEqualTo(1);
    }

    @Test
    void theStatusCheckRefusesAnUnknownState() {
        assertThatThrownBy(() -> insertRegrade(UUID.randomUUID(), review, "DONE", null, null))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void theQualityCheckRefusesAGradeOutOfRange() {
        assertThatThrownBy(() -> insertRegrade(UUID.randomUUID(), review, "COMPLETED", new BigDecimal("100.01"),
                null)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void theForeignKeyRefusesAReviewThatDoesNotExist() {
        assertThatThrownBy(() -> insertRegrade(UUID.randomUUID(), UUID.randomUUID(), "PENDING", null, null))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aSandboxExecutionBelongsToOneRegradeOnly() {
        insertRegrade(UUID.randomUUID(), review, "PENDING", null, "exec-once");

        assertThatThrownBy(() -> insertRegrade(UUID.randomUUID(), review, "PENDING", null, "exec-once"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aRegradeRoundTripsThroughTheRepository() {
        AttemptRegrade pending = pending();
        repository.insert(pending);

        repository.record(pending.regradeId(), RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new BigDecimal("80.00"), Verdict.PASSED, List.of()), NOW);

        AttemptRegrade stored = repository.find(ATTEMPT, pending.regradeId()).orElseThrow();
        assertThat(stored.status()).isEqualTo(RegradeStatus.COMPLETED);
        assertThat(stored.quality()).isEqualByComparingTo("80.00");
        assertThat(stored.verdict()).isEqualTo(Verdict.PASSED);
        assertThat(stored.appliedCommentIds()).isEqualTo(pending.appliedCommentIds());
        assertThat(stored.snapshotSha()).isNull();
        assertThat(stored.completedAt()).isEqualTo(NOW);
        assertThat(repository.findByAttempt(ATTEMPT)).extracting(AttemptRegrade::regradeId)
                .contains(pending.regradeId());
    }

    @Test
    void aPendingRegradeOnlyBecomesLostWhileItIsStillPending() {
        AttemptRegrade pending = pending();
        repository.insert(pending);

        assertThat(repository.markLost(pending.regradeId(), NOW)).isTrue();
        AttemptRegrade lost = repository.find(ATTEMPT, pending.regradeId()).orElseThrow();
        assertThat(lost.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(lost.errorReason()).isEqualTo(AttemptRegrade.RESULT_LOST);

        assertThat(repository.markLost(pending.regradeId(), NOW)).isFalse();
    }

    @Test
    void aRunnerFailureIsRecordedWithItsReason() {
        AttemptRegrade pending = pending();
        repository.insert(pending);

        repository.record(pending.regradeId(), RegradeOutcome.failed(), NOW);

        AttemptRegrade failed = repository.find(ATTEMPT, pending.regradeId()).orElseThrow();
        assertThat(failed.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(failed.errorReason()).isEqualTo(AttemptRegrade.RUNNER_FAILED);
    }

    @Test
    void anotherAttemptCannotReadTheRegrade() {
        AttemptRegrade pending = pending();
        repository.insert(pending);

        assertThat(repository.find("other-attempt", pending.regradeId())).isEqualTo(Optional.empty());
    }

    @Test
    void aPendingRunIsFoundByItsSandboxExecutionAndCloseOnceOnly() {
        AttemptRegrade pending = pending();
        repository.insert(pending);
        repository.record(pending.regradeId(), RegradeOutcome.pending("exec-pg-1",
                new RegradeSnapshot("Acme/regrades", "7".repeat(40))), NOW);

        AttemptRegrade owner = repository.findBySandboxExecution("exec-pg-1").orElseThrow();
        assertThat(owner.regradeId()).isEqualTo(pending.regradeId());
        assertThat(owner.snapshotSha()).isEqualTo("7".repeat(40));
        assertThat(owner.snapshot().repository()).isEqualTo("Acme/regrades");
        assertThat(repository.findBySandboxExecution("unknown-exec")).isEmpty();

        RegradeOutcome graded = RegradeOutcome.finished(RegradeStatus.COMPLETED, new BigDecimal("64.00"),
                Verdict.NOT_PASSED, List.of());
        assertThat(repository.completeIfPending(pending.regradeId(), graded, NOW)).isTrue();
        assertThat(repository.completeIfPending(pending.regradeId(), graded, NOW)).isFalse();

        AttemptRegrade closed = repository.find(ATTEMPT, pending.regradeId()).orElseThrow();
        assertThat(closed.status()).isEqualTo(RegradeStatus.COMPLETED);
        assertThat(closed.quality()).isEqualByComparingTo("64.00");
        assertThat(closed.snapshotSha()).isEqualTo("7".repeat(40));
        assertThat(repository.findBySandboxExecution("exec-pg-1")).isPresent();
    }

    @Test
    void aFastResultClosedWhilePendingIsNotReopenedByTheLatePendingOutcome() {
        AttemptRegrade pending = pending();
        repository.insert(pending);
        RegradeSnapshot snapshot = new RegradeSnapshot("Acme/regrades", "7".repeat(40));
        assertThat(repository.recordSnapshot(pending.regradeId(), snapshot)).isTrue();
        assertThat(repository.bindSandboxExecution(pending.regradeId(), "exec-fast")).isTrue();
        assertThat(repository.completeIfPending(pending.regradeId(), RegradeOutcome.finished(
                RegradeStatus.COMPLETED, new BigDecimal("90.00"), Verdict.PASSED, List.of()), NOW)).isTrue();

        repository.record(pending.regradeId(), RegradeOutcome.pending("exec-fast", snapshot), NOW);

        AttemptRegrade closed = repository.find(ATTEMPT, pending.regradeId()).orElseThrow();
        assertThat(closed.status()).isEqualTo(RegradeStatus.COMPLETED);
        assertThat(closed.quality()).isEqualByComparingTo("90.00");
        assertThat(repository.findBySandboxExecution("exec-fast")).isPresent();
    }

    @Test
    void aSnapshotIsRegisteredOnceAndOnlyForAPendingRow() {
        AttemptRegrade pending = pending();
        repository.insert(pending);
        RegradeSnapshot snapshot = new RegradeSnapshot("Acme/regrades", "7".repeat(40));

        assertThat(repository.recordSnapshot(pending.regradeId(), snapshot)).isTrue();
        assertThat(repository.recordSnapshot(pending.regradeId(),
                new RegradeSnapshot("Other/regrades", "8".repeat(40)))).isFalse();
        assertThat(repository.recordSnapshot(UUID.randomUUID(), snapshot)).isFalse();
        assertThat(repository.find(ATTEMPT, pending.regradeId()).orElseThrow().snapshotSha())
                .isEqualTo(snapshot.sha());

        repository.completeIfPending(pending.regradeId(), RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new BigDecimal("70.00"), Verdict.PASSED, List.of()), NOW);
        assertThat(repository.recordSnapshot(pending.regradeId(), snapshot)).isFalse();
    }

    @Test
    void anExecutionIsBoundOnceAndOnlyWhilePending() {
        AttemptRegrade pending = pending();
        repository.insert(pending);

        assertThat(repository.bindSandboxExecution(pending.regradeId(), "exec-a")).isTrue();
        assertThat(repository.bindSandboxExecution(pending.regradeId(), "exec-b")).isFalse();

        assertThat(repository.findBySandboxExecution("exec-a")).isPresent();
        assertThat(repository.findBySandboxExecution("exec-b")).isEmpty();
    }

    @Test
    void aSandboxFailureKeepsItsReasonAndTheSnapshotItCommitted() {
        AttemptRegrade pending = pending();
        repository.insert(pending);
        repository.record(pending.regradeId(), RegradeOutcome.failed(AttemptRegrade.SANDBOX_UNAVAILABLE,
                new RegradeSnapshot("Acme/regrades", "8".repeat(40))), NOW);

        AttemptRegrade failed = repository.find(ATTEMPT, pending.regradeId()).orElseThrow();
        assertThat(failed.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(failed.errorReason()).isEqualTo(AttemptRegrade.SANDBOX_UNAVAILABLE);
        assertThat(failed.snapshotSha()).isEqualTo("8".repeat(40));
    }

    private AttemptRegrade pending() {
        return new AttemptRegrade(UUID.randomUUID(), ATTEMPT, review, null, SHA,
                List.of(UUID.randomUUID(), UUID.randomUUID()), null, RegradeStatus.PENDING, null, null, List.of(),
                null, "professor-1", NOW, null);
    }

    private void insertRegrade(UUID regradeId, UUID codeReview, String status, BigDecimal quality,
            String sandboxExecution) {
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, code_review_id, submitted_sha,"
                + " applied_comment_ids, status, quality, sandbox_execution_id, requested_by, requested_at)"
                + " VALUES (?, ?, ?, ?, '', ?, ?, ?, 'professor-1', now())",
                regradeId, ATTEMPT, codeReview, SHA, status, quality, sandboxExecution);
    }

    @Configuration
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        AttemptRegradeRepository repository(JdbcTemplate template) {
            return new AttemptRegradeRepository(template, JsonMapper.builder().build());
        }
    }
}

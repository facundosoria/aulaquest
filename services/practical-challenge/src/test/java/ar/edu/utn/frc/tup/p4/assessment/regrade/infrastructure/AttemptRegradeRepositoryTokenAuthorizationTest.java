package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exact snapshot-repository lookup used by the read-token authorization. The
 * isolated H2 schema carries only the columns the query reads, so no
 * production consumer, lease or Kafka path is involved.
 */
class AttemptRegradeRepositoryTokenAuthorizationTest {

    private static final String DATABASE = "jdbc:h2:mem:regrade-token-authorization;DB_CLOSE_DELAY=-1";
    private static final String SHA = "a".repeat(40);

    private JdbcTemplate jdbc;
    private AttemptRegradeRepository repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(DATABASE, "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS attempt_regrades");
        jdbc.execute("DROP TABLE IF EXISTS attempts");
        jdbc.execute("CREATE TABLE attempts (attempt_id VARCHAR(36) PRIMARY KEY, "
                + "course_cohort_id VARCHAR(36), provisioning_status VARCHAR(16) NOT NULL)");
        jdbc.execute("CREATE TABLE attempt_regrades (regrade_id VARCHAR(36) PRIMARY KEY, "
                + "attempt_id VARCHAR(36) NOT NULL, code_review_id VARCHAR(36), base_correction_id VARCHAR(36), "
                + "submitted_sha VARCHAR(64), applied_comment_ids VARCHAR(4096), snapshot_repo VARCHAR(255), "
                + "snapshot_sha VARCHAR(64), status VARCHAR(16) NOT NULL, quality DECIMAL(5,2), "
                + "verdict VARCHAR(32), feedback VARCHAR(4096), error_reason VARCHAR(255), "
                + "requested_by VARCHAR(255), requested_at TIMESTAMP, completed_at TIMESTAMP, "
                + "sandbox_execution_id VARCHAR(255))");
        repository = new AttemptRegradeRepository(jdbc, JsonMapper.builder().build());
    }

    @Test
    void returnsDistinctCohortsAcrossRepeatedSnapshotsIgnoringCase() {
        attempt("attempt-1", "cohort-1", "READY");
        attempt("attempt-2", "cohort-1", "READY");
        attempt("attempt-3", "cohort-2", "READY");
        regrade("attempt-1", "Cohort-Org/regrades");
        regrade("attempt-2", "cohort-org/REGRADES");
        regrade("attempt-3", "COHORT-ORG/regrades");

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades"))
                .containsExactlyInAnyOrder("cohort-1", "cohort-2");
    }

    @Test
    void excludesAttemptsThatAreNotReady() {
        attempt("ready-attempt", "cohort-1", "READY");
        attempt("failed-attempt", "cohort-2", "FAILED");
        attempt("provisioning-attempt", "cohort-3", "PROVISIONING");
        regrade("ready-attempt", "cohort-org/regrades");
        regrade("failed-attempt", "cohort-org/regrades");
        regrade("provisioning-attempt", "cohort-org/regrades");

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades"))
                .containsExactly("cohort-1");
    }

    @Test
    void doesNotMatchAnotherRepositoryOrAnotherOwner() {
        attempt("attempt-1", "cohort-1", "READY");
        regrade("attempt-1", "cohort-org/regrades");
        regrade("attempt-1", "other-org/regrades");
        regrade("attempt-1", "cohort-org/other");

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades"))
                .containsExactly("cohort-1");
        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/unknown")).isEmpty();
    }

    @Test
    void keepsNullCohortsSoTheServiceCanFailClosed() {
        attempt("legacy-attempt", null, "READY");
        regrade("legacy-attempt", "cohort-org/regrades");

        List<String> cohorts = repository.findCohortIdsBySnapshotRepository("cohort-org/regrades");

        assertThat(cohorts).hasSize(1);
        assertThat(cohorts.getFirst()).isNull();
    }

    @Test
    void returnsEmptyWhenNoSnapshotReferencesTheRepository() {
        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades")).isEmpty();
    }

    @Test
    void aPendingRegradeAuthorizesItsRepositoryOnlyAfterTheSnapshotIsDurable() {
        attempt("attempt-1", "cohort-1", "READY");
        UUID regradeId = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, snapshot_repo, snapshot_sha, status)"
                + " VALUES (?, ?, NULL, NULL, 'PENDING')", regradeId, "attempt-1");

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades")).isEmpty();

        assertThat(repository.recordSnapshot(regradeId,
                new RegradeSnapshot("cohort-org/regrades", SHA))).isTrue();

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades"))
                .containsExactly("cohort-1");
        assertThat(repository.findCohortIdsBySnapshotRepository("other-org/regrades")).isEmpty();
    }

    @Test
    void aSnapshotIsRegisteredOnlyOnceForAPendingRow() {
        attempt("attempt-1", "cohort-1", "READY");
        UUID regradeId = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, snapshot_repo, snapshot_sha, status)"
                + " VALUES (?, ?, NULL, NULL, 'PENDING')", regradeId, "attempt-1");

        assertThat(repository.recordSnapshot(regradeId,
                new RegradeSnapshot("cohort-org/regrades", SHA))).isTrue();
        assertThat(repository.recordSnapshot(regradeId,
                new RegradeSnapshot("other-org/regrades", SHA))).isFalse();
        assertThat(repository.recordSnapshot(UUID.randomUUID(),
                new RegradeSnapshot("cohort-org/regrades", SHA))).isFalse();

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades"))
                .containsExactly("cohort-1");
        assertThat(repository.findCohortIdsBySnapshotRepository("other-org/regrades")).isEmpty();
    }

    @Test
    void aFastResultClosedWhilePendingIsNotReopenedNorOverwrittenByALateReturn() {
        attempt("attempt-1", "cohort-1", "READY");
        UUID regradeId = UUID.randomUUID();
        insertPending(regradeId, "attempt-1");
        RegradeSnapshot snapshot = new RegradeSnapshot("cohort-org/regrades", SHA);

        assertThat(repository.recordSnapshot(regradeId, snapshot)).isTrue();
        assertThat(repository.bindSandboxExecution(regradeId, "exec-fast")).isTrue();
        assertThat(repository.completeIfPending(regradeId, RegradeOutcome.finished(RegradeStatus.COMPLETED,
                new java.math.BigDecimal("90.00"), Verdict.PASSED, List.of()),
                java.time.Instant.parse("2026-10-25T12:00:00Z"))).isTrue();

        repository.record(regradeId, RegradeOutcome.pending("exec-fast", snapshot),
                java.time.Instant.parse("2026-10-25T12:00:01Z"));
        repository.record(regradeId, RegradeOutcome.failed(AttemptRegrade.SANDBOX_UNAVAILABLE, snapshot),
                java.time.Instant.parse("2026-10-25T12:00:02Z"));

        AttemptRegrade closed = repository.findByRegradeId(regradeId).orElseThrow();
        assertThat(closed.status()).isEqualTo(RegradeStatus.COMPLETED);
        assertThat(closed.quality()).isEqualByComparingTo("90.00");
        assertThat(closed.errorReason()).isNull();
        assertThat(repository.findBySandboxExecution("exec-fast")).isPresent();
    }

    @Test
    void excludesRowsWithoutAPersistedSnapshotCommit() {
        attempt("null-sha-attempt", "cohort-1", "READY");
        attempt("empty-sha-attempt", "cohort-2", "READY");
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, snapshot_repo, snapshot_sha, status)"
                + " VALUES (?, ?, ?, NULL, 'PENDING')",
                UUID.randomUUID().toString(), "null-sha-attempt", "cohort-org/regrades");
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, snapshot_repo, snapshot_sha, status)"
                + " VALUES (?, ?, ?, '', 'PENDING')",
                UUID.randomUUID().toString(), "empty-sha-attempt", "cohort-org/regrades");

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades")).isEmpty();
    }

    @Test
    void requiresTheAttemptRowToExist() {
        regrade("missing-attempt", "cohort-org/regrades");

        assertThat(repository.findCohortIdsBySnapshotRepository("cohort-org/regrades")).isEmpty();
    }

    private void attempt(String attemptId, String cohortId, String status) {
        jdbc.update("INSERT INTO attempts (attempt_id, course_cohort_id, provisioning_status) VALUES (?, ?, ?)",
                attemptId, cohortId, status);
    }

    private void insertPending(UUID regradeId, String attemptId) {
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, applied_comment_ids, status, "
                + "requested_at) VALUES (?, ?, '', 'PENDING', now())", regradeId.toString(), attemptId);
    }

    private void regrade(String attemptId, String snapshotRepository) {
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, snapshot_repo, snapshot_sha, status)"
                + " VALUES (?, ?, ?, ?, 'PENDING')",
                UUID.randomUUID().toString(), attemptId, snapshotRepository, SHA);
    }
}

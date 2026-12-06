package ar.edu.utn.frc.tup.p4.authoring;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V75 on real PostgreSQL: the durable operation and proposal tables, their
 * uniqueness, and the conditional updates that make idempotency and dispatcher
 * fencing hold when two workers race.
 */
@Testcontainers(disabledWithoutDocker = true)
class AuthoringOperationPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AuthoringOperationPostgresTest.class);

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
    }

    @Test
    void migrationCreatesBothTablesAndTheirUniqueness() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_operations') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_proposals') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'authoring_operations'"
                + " AND indexname = 'ux_authoring_operations_idempotency'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'authoring_proposals'"
                + " AND indexname = 'ux_authoring_proposals_operation_id'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE "
                + "table_name = 'authoring_operations' AND column_name IN "
                + "('poll_claim_token', 'poll_claimed_until')", Integer.class)).isEqualTo(2);
    }

    @Test
    void concurrentInsertOfTheSameIdempotencyKeyKeepsOneOperation() throws Exception {
        String teacher = "teacher-concurrent";
        String challenge = "challenge-concurrent";
        String key = "key-concurrent";
        AtomicInteger inserted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                executor.execute(() -> {
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        insertOperation(UUID.randomUUID().toString(), teacher, challenge, key);
                        inserted.incrementAndGet();
                    } catch (DataAccessException duplicate) {
                        rejected.incrementAndGet();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
        assertThat(inserted.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM authoring_operations WHERE teacher_id = ? "
                + "AND challenge_id = ?", Integer.class, teacher, challenge)).isEqualTo(1);
    }

    @Test
    void oneProposalPerOperationIsEnforcedByTheDatabase() {
        String operation = UUID.randomUUID().toString();
        insertOperation(operation, "teacher-proposal", "challenge-proposal", "key-proposal");
        insertProposal(UUID.randomUUID().toString(), operation);

        assertThatThrownBy(() -> insertProposal(UUID.randomUUID().toString(), operation))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void concurrentDispatchClaimsOfOneOperationYieldOneOwner() throws Exception {
        String operation = UUID.randomUUID().toString();
        insertOperation(operation, "teacher-claim", "challenge-claim", "key-claim");
        Instant now = Instant.parse("2026-10-22T12:00:00Z");
        AtomicInteger claimed = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                String token = UUID.randomUUID().toString();
                executor.execute(() -> {
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        int updated = jdbc.update("UPDATE authoring_operations SET dispatch_attempts = "
                                + "dispatch_attempts + 1, dispatch_claim_token = ?, dispatch_claimed_until = ?, "
                                + "updated_at = ? WHERE id = ? AND status = 'PENDING_DISPATCH' "
                                + "AND (dispatch_claimed_until IS NULL OR dispatch_claimed_until < ?)",
                                token, Timestamp.from(now.plusSeconds(30)), Timestamp.from(now), operation,
                                Timestamp.from(now));
                        claimed.addAndGet(updated);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
        assertThat(claimed.get()).isEqualTo(1);
    }

    private static void insertOperation(String id, String teacher, String challenge, String key) {
        jdbc.update("INSERT INTO authoring_operations (id, challenge_id, teacher_id, course_cohort_id, "
                + "idempotency_key, payload_sha256, base_revision, snapshot_sha256, instruction, snapshot, status, "
                + "next_dispatch_at, expires_at, request_id, traceparent, created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, '[]'::jsonb, 'PENDING_DISPATCH', now(), now() + interval '10 minutes', "
                + "'request-1', '00-00000000000000000000000000000001-0000000000000001-01', now(), now())",
                id, challenge, teacher, "cohort-1", key, "a".repeat(64), "b".repeat(40), "c".repeat(64),
                "instruction");
    }

    private static void insertProposal(String id, String operation) {
        jdbc.update("INSERT INTO authoring_proposals (id, operation_id, challenge_id, teacher_id, base_revision, "
                + "snapshot_sha256, change_set, content_sha256, status, created_at, updated_at, expires_at) "
                + "VALUES (?, ?, 'challenge-proposal', 'teacher-proposal', ?, ?, '{}'::jsonb, ?, "
                + "'PENDING_REVIEW', now(), now(), now() + interval '7 days')",
                id, operation, "b".repeat(40), "c".repeat(64), "d".repeat(64));
    }
}

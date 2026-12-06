package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.ManualGradingService;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import java.sql.Connection;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Canonical demo data must close and reset against the real migrated schema. */
@SpringBootTest(classes = {ClosureScenariosTest.Persistence.class, ClosureScenariosTest.NewServices.class})
class DevSeedPersistenceTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(DevSeedPersistenceTest.class);
    private static final UUID ATTEMPT = UUID.fromString("dddddddd-0000-4000-8000-000000000002");
    private static final UUID CHALLENGE = UUID.fromString("bbbbbbbb-0000-4000-8000-000000000002");
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptCompletionService completion;
    @Autowired ManualGradingService grading;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean CourseAccessClient courses;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE challenge, outbox_event CASCADE");
    }

    @Test
    void seededCorrectionCommitsResultProgressAndClosure() throws Exception {
        seed();
        assertThat(attempts.findById(ATTEMPT).orElseThrow().getEffectiveRetries()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT active_attempt_key FROM attempt WHERE id = ?", String.class, ATTEMPT))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT active_attempt_key FROM attempt WHERE status = 'STARTED'", String.class))
                .endsWith(":00000000-0000-4000-8000-000000000010");
        assertThat(completion.process(ATTEMPT, new ResultadoCorreccionRequest(
                new BigDecimal("80"), null, "seed-idempotency-key-002", null))).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM attempt WHERE id = ?", String.class, ATTEMPT))
                .isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_result WHERE attempt_id = ?", Integer.class,
                ATTEMPT)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_progress WHERE challenge_id = ?", Integer.class,
                CHALLENGE)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE aggregate_id = ?", Integer.class,
                ATTEMPT)).isEqualTo(1);
    }

    @Test
    void repeatableResetsUsedDemoAndPreservesUnrelatedChallenges() throws Exception {
        seed();
        UUID unrelated = UUID.randomUUID();
        jdbc.update("INSERT INTO challenge (id, organization_id, author_id, type, status, created_by) "
                + "SELECT ?, organization_id, author_id, type, 'DRAFT', created_by FROM challenge WHERE id = ?",
                unrelated, CHALLENGE);
        jdbc.update("INSERT INTO attempt_ai_evaluation (source_event_id, attempt_id, source_event_type, "
                + "course_cohort_id, learner_id) SELECT ?, id, 'SCORE_NOT_EVALUATED', course_id, student_id "
                + "FROM attempt WHERE id = ?", UUID.randomUUID(), ATTEMPT);
        jdbc.update("INSERT INTO attempt_criterion_score (id, attempt_id, criterion_id, weight, score, "
                + "contribution, created_at) VALUES (?, ?, 'rubric', 100, 80, 80, now())", UUID.randomUUID(), ATTEMPT);
        jdbc.update("INSERT INTO challenge_publication_revision (id, challenge_id, operation_id, draft_revision, "
                + "status, created_at) VALUES (?, ?, ?, 'digest', 'FROZEN_PENDING', now())", UUID.randomUUID(),
                CHALLENGE, UUID.randomUUID());
        completion.process(ATTEMPT, new ResultadoCorreccionRequest(
                new BigDecimal("80"), null, "seed-idempotency-key-002", null));
        addDependentRows();
        seed();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge WHERE id = ?",
                Integer.class, unrelated)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_ai_evaluation", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_criterion_score", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_publication_revision", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE id = ? AND status = 'SUBMITTED'",
                Integer.class, ATTEMPT)).isEqualTo(1);
    }

    @Test
    void foreignAttemptIsMissingEvenWhileItsRowIsLocked() throws Exception {
        seed();
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (var query = holder.prepareStatement("SELECT id FROM attempt WHERE id = ? FOR UPDATE")) {
                query.setObject(1, ATTEMPT);
                query.executeQuery().close();
                assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL lock_timeout = '100ms'");
                    grading.grade(CHALLENGE, ATTEMPT, new BigDecimal("80"), UUID.randomUUID(), true, UUID.randomUUID());
                })).isInstanceOf(AttemptNotFoundException.class);
            } finally {
                holder.rollback();
            }
        }
    }

    private void addDependentRows() {
        UUID revision = UUID.randomUUID();
        UUID closure = jdbc.queryForObject("SELECT id FROM outbox_event WHERE aggregate_id = ?", UUID.class, ATTEMPT);
        jdbc.update("INSERT INTO attempt_grade_revision (id, attempt_id, source, source_revision, source_audit_id, "
                + "quality, received_at, application_status) VALUES (?, ?, 'THEORETICAL', 2, 'audit', 80, now(), 'APPLIED')",
                revision, ATTEMPT);
        jdbc.update("INSERT INTO attempt_result_propagation (id, attempt_id, grade_revision_id, result_revision, "
                + "closure_event_id, event_type, payload, status, created_at) "
                + "VALUES (?, ?, ?, 2, ?, 'CHALLENGE_COMPLETED', '{}', 'PENDING', now())",
                UUID.randomUUID(), ATTEMPT, revision, closure);
        jdbc.update("INSERT INTO attempt_grade_revision_conflict (id, attempt_id, source, source_revision, "
                + "source_audit_id, reason, detected_at) VALUES (?, ?, 'THEORETICAL', 2, 'other', 'CONFLICT', now())",
                UUID.randomUUID(), ATTEMPT);
        jdbc.update("INSERT INTO attempt_reversal (event_id, closure_event_id, attempt_id, reason, requested_by, "
                + "requested_by_role, requested_at, status) VALUES (?, ?, ?, 'demo', ?, 'ADMIN', now(), 'PENDING')",
                UUID.randomUUID(), closure, ATTEMPT, UUID.randomUUID());
        jdbc.update("INSERT INTO student_daily_streak_claim (id, organization_id, course_cohort_id, user_id, "
                + "claim_date, attempt_id, bonus_xp, bonus_coins) SELECT ?, organization_id, course_id, student_id, "
                + "current_date, id, 1, 1 FROM attempt WHERE id = ?", UUID.randomUUID(), ATTEMPT);
        jdbc.update("INSERT INTO student_streak_claim (id, course_cohort_id, user_id, attempt_id, type, claim_date, "
                + "streak_length, bonus_xp, bonus_coins) SELECT ?, course_id, student_id, id, 'DAILY_GOAL', current_date, "
                + "1, 1, 1 FROM attempt WHERE id = ?", UUID.randomUUID(), ATTEMPT);
        jdbc.update("INSERT INTO attempt_streak_snapshot (attempt_id, daily_passed_count, daily_streak_days, "
                + "challenge_streak_count, daily_boost_percent, challenge_boost_percent) VALUES (?, 1, 1, 1, 0, 0)",
                ATTEMPT);
    }

    private void seed() throws Exception {
        String sql = Files.readString(Path.of("src/main/resources/db/seed/R__dev_seed_data.sql"))
                .replace("${dev_organization_id}", TestOrganizations.TEST_ORGANIZATION.toString());
        new TransactionTemplate(transactions).executeWithoutResult(status -> ScriptUtils.executeSqlScript(
                DataSourceUtils.getConnection(dataSource), new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8))));
    }
}

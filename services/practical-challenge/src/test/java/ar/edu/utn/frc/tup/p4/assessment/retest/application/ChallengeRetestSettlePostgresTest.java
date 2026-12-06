package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.GradeView;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService.BatchView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Confirming a batch under real transactions on PostgreSQL. The grade service joins the transaction of the
 * confirmation, so a refusal marks it rollback-only; the outcome of the item must still be stored, and the
 * confirmation must answer instead of failing with an unexpected rollback.
 */
@SpringJUnitConfig(ChallengeRetestSettlePostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class ChallengeRetestSettlePostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(ChallengeRetestSettlePostgresTest.class);

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000c3");
    private static final UUID CORRECTION = UUID.fromString("33333333-3333-3333-3333-333333333334");
    private static final String PROFESSOR = "professor-1";
    private static final String TESTS = "b".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    @Autowired
    private ChallengeRetestService service;
    @Autowired
    private RetestRepository retests;
    @Autowired
    private AttemptGradeAdjustmentService adjustments;
    @Autowired
    private JdbcTemplate jdbc;

    private String challenge;

    @BeforeEach
    void seedChallenge() {
        Config.staleRead = null;
        jdbc.update("DELETE FROM challenge_retest_items");
        jdbc.update("DELETE FROM challenge_retest_batches");
        jdbc.update("DELETE FROM attempt_regrades");
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        challenge = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,tests_version_commit_sha,creation_datetime,version,"
                + "organization_id) VALUES (?, ?, 'test', 'https://example.invalid', 'sha', ?, now(), 1, ?)",
                challenge, type, TESTS, ORGANIZATION);
    }

    @Test
    void aGradeThatChangesAfterTheBatchWasReadEndsSupersededWithoutAnUnexpectedRollback() {
        String attempt = gradedAttempt(true);
        UUID batch = batchWithRerun(attempt, "90.00");
        // The professor adjusts by hand after the confirmation read the grade but before it took the lock.
        adjustments.adjust(attempt, PROFESSOR,
                new AdjustCommand(new BigDecimal("75.00"), "Adjusted by hand after reading the exam.", null, false));
        Config.staleRead = new GradeView(attempt, 1, new BigDecimal("70.00"), null, List.of());

        BatchView confirmed = service.confirm(challenge, batch, PROFESSOR, Set.of());

        assertThat(confirmed.batch().isConfirmed()).isTrue();
        assertItem(batch, RetestItemStatus.SUPERSEDED, RetestReasonCode.GRADE_CHANGED);
        assertThat(revisions(attempt)).containsExactly(2);
        assertThat(jdbc.queryForObject("SELECT quality FROM attempt_grade_adjustments WHERE attempt_id = ?",
                BigDecimal.class, attempt)).isEqualByComparingTo("75.00");
    }

    @Test
    void anAdjustmentTheGradeServiceRefusesEndsAsAConflictWithoutAnUnexpectedRollback() {
        String attempt = gradedAttempt(false);
        UUID batch = batchWithRerun(attempt, "90.00");
        Config.staleRead = new GradeView(attempt, 1, new BigDecimal("70.00"), null, List.of());

        BatchView confirmed = service.confirm(challenge, batch, PROFESSOR, Set.of());

        assertThat(confirmed.batch().isConfirmed()).isTrue();
        assertItem(batch, RetestItemStatus.CONFLICT, RetestReasonCode.ADJUSTMENT_REFUSED);
        assertThat(revisions(attempt)).isEmpty();
    }

    @Test
    void aGradeThatIsStillCurrentIsAppliedAsTheNextRevision() {
        String attempt = gradedAttempt(true);
        UUID batch = batchWithRerun(attempt, "90.00");

        service.confirm(challenge, batch, PROFESSOR, Set.of());

        assertItem(batch, RetestItemStatus.APPLIED, null);
        assertThat(revisions(attempt)).containsExactly(2);
    }

    private void assertItem(UUID batch, RetestItemStatus status, RetestReasonCode reason) {
        RetestItem item = retests.findItems(batch).get(0).item();
        assertThat(item.status()).isEqualTo(status);
        assertThat(item.reasonCode()).isEqualTo(reason);
    }

    private List<Integer> revisions(String attempt) {
        return jdbc.queryForList("SELECT grade_revision FROM attempt_grade_adjustments WHERE attempt_id = ?"
                + " ORDER BY grade_revision", Integer.class, attempt);
    }

    /** An attempt with revision 1 at 70.00, announced to the Motor or, when not, without any final correction. */
    private String gradedAttempt(boolean announced) {
        String attempt = UUID.randomUUID().toString();
        if (announced) {
            new PublishedGradeStore(jdbc).recordFirst(attempt, EngineCorrectionStatus.COMPLETED,
                    new BigDecimal("70.00"), CORRECTION, null);
        }
        return attempt;
    }

    /** A finished batch whose only item was run again and graded {@code proposed}, waiting for the confirmation. */
    private UUID batchWithRerun(String attempt, String proposed) {
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, challenge, TESTS, "fixed test 3",
                PROFESSOR, NOW, "key-" + UUID.randomUUID(), "h".repeat(64), RetestLlmPolicy.KEEP,
                RetestRubricMode.PINNED, null, null);
        retests.insertBatch(batch);
        RetestItem item = RetestItem.queued(batch, attempt, RetestGradingKind.ENGINE, new BigDecimal("70.00"), 1);
        retests.insertItems(List.of(item));
        retests.claimQueued(5, NOW);
        UUID regrade = UUID.randomUUID();
        jdbc.update("INSERT INTO attempt_regrades (regrade_id, attempt_id, code_review_id, submitted_sha,"
                + " applied_comment_ids, status, quality, requested_by, requested_at, completed_at)"
                + " VALUES (?, ?, NULL, ?, '', 'COMPLETED', ?, 'professor-1', now(), now())",
                regrade, attempt, "c".repeat(40), new BigDecimal(proposed));
        retests.markDispatched(item.itemId(), regrade);
        return batch.batchId();
    }

    /** Real transaction manager, grade service and repositories; only the lookups that are not under test are stubs. */
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Config {

        /** When set, the grade service answers this read, as if the grade changed right after it. */
        static volatile GradeView staleRead;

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
        PlatformTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager manager) {
            return new TransactionTemplate(manager);
        }

        @Bean
        RetestRepository retestRepository(JdbcTemplate template) {
            return new RetestRepository(template);
        }

        @Bean
        AttemptGradeAdjustmentService adjustmentService(JdbcTemplate template) {
            EngineCorrectionJpaRepository corrections = mock(EngineCorrectionJpaRepository.class);
            return new AttemptGradeAdjustmentService(new AttemptGradeAdjustmentRepository(template), corrections,
                    Clock.systemUTC(), mock(EventPublisher.class)) {
                @Override
                public GradeView view(String attemptId) {
                    return staleRead != null ? staleRead : super.view(attemptId);
                }
            };
        }

        @Bean
        ChallengeRetestService retestService(RetestRepository retests, AttemptGradeAdjustmentService adjustments,
                TransactionTemplate transaction) {
            PlanRetestGrader planGrader = mock(PlanRetestGrader.class);
            org.mockito.Mockito.when(planGrader.assess(org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any())).thenAnswer(call -> call.getArgument(1));
            return new ChallengeRetestService(mock(RetestChallenges.class), retests, adjustments,
                    mock(ClosedCourseGuard.class), planGrader, transaction, Clock.fixed(NOW, ZoneOffset.UTC));
        }
    }
}

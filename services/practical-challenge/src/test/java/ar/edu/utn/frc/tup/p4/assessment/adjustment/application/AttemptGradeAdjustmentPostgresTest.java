package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriterionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentManualGradingException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real transactions and V59/V85 constraints: revisions never repeat, the grade is sealed, the chain is kept,
 * and revision 2 starts from the first graded announcement to the Motor.
 */
@SpringJUnitConfig(AttemptGradeAdjustmentPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class AttemptGradeAdjustmentPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptGradeAdjustmentPostgresTest.class);

    private static final String PROFESSOR = "professor-1";
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final UUID CORRECTION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    /** An inline attempt: graded by rules, so it has no correction row. */
    private static final String INLINE_ATTEMPT = "66666666-6666-6666-6666-666666666666";
    private static final BigDecimal CORRECTED = new BigDecimal("70.00");
    private static final String REASON = "Compiles; a missing semicolon cost the grade.";
    private static final int CONCURRENT_ADJUSTMENTS = 2;
    private static final long WAIT_SECONDS = 30;

    @Autowired
    private AttemptGradeAdjustmentService service;
    @Autowired
    private AttemptGradeAdjustmentRepository repository;
    @Autowired
    private GradeAdjustmentBaselineProvider baselineProvider;
    @Autowired
    private DataSourceTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationCreatesTheTableAndItsConstraints() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_grade_adjustments') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(count("SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_name ="
                + " 'attempt_grade_adjustments' AND constraint_type = 'UNIQUE'")).isEqualTo(1);
    }

    @Test
    void twoAdjustmentsDecidedOnTheSameRevisionAppendOnlyOne() throws Exception {
        String attempt = announcedAttempt();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<GradeAdjustment>> writes = IntStream.range(0, 2).mapToObj(index -> pool.submit(() -> {
                start.await();
                return service.adjustIfCurrent(attempt, PROFESSOR,
                        new AdjustCommand(new BigDecimal("8" + index + ".00"), REASON, null, false), 1);
            })).toList();
            start.countDown();
            int stale = 0;
            int stored = 0;
            for (Future<GradeAdjustment> write : writes) {
                try {
                    assertThat(write.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();
                    stored++;
                } catch (java.util.concurrent.ExecutionException failure) {
                    assertThat(failure.getCause()).isInstanceOf(GradeAdjustmentStaleException.class);
                    stale++;
                }
            }
            assertThat(stored).isEqualTo(1);
            assertThat(stale).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForList("SELECT grade_revision FROM attempt_grade_adjustments WHERE attempt_id = ?",
                Integer.class, attempt)).containsExactly(2);
    }

    @Test
    void concurrentAdjustmentsOfOneAttemptGetDistinctRevisions() throws Exception {
        String attempt = announcedAttempt();
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_ADJUSTMENTS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<GradeAdjustment>> writes = IntStream.range(0, CONCURRENT_ADJUSTMENTS)
                    .mapToObj(index -> pool.submit(racingAdjustment(attempt, start, "8" + index + ".00"))).toList();
            start.countDown();
            for (Future<GradeAdjustment> write : writes) {
                assertThat(write.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();
            }
        } finally {
            pool.shutdownNow();
        }
        List<Integer> revisions = jdbc.queryForList("SELECT grade_revision FROM attempt_grade_adjustments"
                + " WHERE attempt_id = ? ORDER BY grade_revision", Integer.class, attempt);
        assertThat(revisions).containsExactly(2, 3);
    }

    @Test
    void eachAdjustmentKeepsTheGradeItReplaces() {
        String attempt = announcedAttempt();
        service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));
        service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("90.50"), REASON, null, false));

        List<BigDecimal> previous = jdbc.queryForList("SELECT previous_quality FROM attempt_grade_adjustments"
                + " WHERE attempt_id = ? ORDER BY grade_revision", BigDecimal.class, attempt);
        assertThat(previous).hasSize(2);
        assertThat(previous.get(0)).isEqualByComparingTo("70.00");
        assertThat(previous.get(1)).isEqualByComparingTo("80.00");
        assertThat(service.view(attempt).adjustments()).extracting(GradeAdjustment::gradeRevision).containsExactly(3, 2);
    }

    @Test
    void anAttemptTheMotorGradesByHandIsRefusedAndNothingIsStored() {
        String manual = attemptWithMode("MANUAL");
        String automatic = attemptWithMode("AUTOMATIC");
        String legacy = attemptWithMode(null);

        assertThatThrownBy(() -> service.adjust(manual, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON,
                null, false))).isInstanceOf(GradeAdjustmentManualGradingException.class);
        assertThat(service.adjust(automatic, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false)))
                .isNotNull();
        assertThat(service.adjust(legacy, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false)))
                .isNotNull();

        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = '" + manual + "'"))
                .isZero();
    }

    @Test
    void theFirstGradedAnnouncementIsTheBaseAndALaterOneDoesNotReplaceIt() {
        String attempt = UUID.randomUUID().toString();
        announce(attempt, EngineCorrectionStatus.NO_COMPILE, new BigDecimal("0.00"));
        announce(attempt, EngineCorrectionStatus.COMPLETED, new BigDecimal("95.00"));

        service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));

        assertThat(jdbc.queryForObject("SELECT previous_quality FROM attempt_grade_adjustments WHERE attempt_id = ?",
                BigDecimal.class, attempt)).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("SELECT status FROM attempt_published_grades WHERE attempt_id = ?",
                String.class, attempt)).isEqualTo("NO_COMPILE");
    }

    @Test
    void anAttemptWithoutAGradedAnnouncementIsNotAdjusted() {
        String attempt = UUID.randomUUID().toString();

        assertThatThrownBy(() -> service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON,
                null, false))).isInstanceOf(GradeAdjustmentConflictException.class);
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = ?", attempt)).isZero();
    }

    @Test
    void anInlineAttemptIsAdjustedAndStoredWithoutCorrectionRow() {
        new PublishedGradeStore(jdbc).recordFirst(INLINE_ATTEMPT, EngineCorrectionStatus.COMPLETED,
                new BigDecimal("50.00"), null, null);

        GradeAdjustment stored = service.adjust(INLINE_ATTEMPT, PROFESSOR,
                new AdjustCommand(new BigDecimal("85.00"), REASON, null, false));

        assertThat(stored.previousQuality()).isEqualByComparingTo("50.00");
        assertThat(stored.correctionId()).isNull();
        assertThat(jdbc.queryForObject("SELECT correction_id FROM attempt_grade_adjustments WHERE id = ?",
                UUID.class, stored.adjustmentId())).isNull();
        assertThat(service.view(INLINE_ATTEMPT).currentQuality()).isEqualByComparingTo("85.00");
    }

    @Test
    void theStoredGradeCannotBeEditedOrDeleted() {
        GradeAdjustment stored = service.adjust(announcedAttempt(), PROFESSOR,
                new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));

        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_grade_adjustments SET quality = 1 WHERE id = ?",
                stored.adjustmentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_grade_adjustments SET reason = 'changed' WHERE id = ?",
                stored.adjustmentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM attempt_grade_adjustments WHERE id = ?",
                stored.adjustmentId())).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT quality FROM attempt_grade_adjustments WHERE id = ?", BigDecimal.class,
                stored.adjustmentId())).isEqualByComparingTo("80.00");
    }

    @Test
    void noColumnOfAStoredAdjustmentCanChangeAndItHasNoDeliveryStatus() {
        GradeAdjustment stored = service.adjust(announcedAttempt(), PROFESSOR,
                new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));

        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_grade_adjustments SET performed_by = 'other' WHERE id = ?",
                stored.adjustmentId())).isInstanceOf(DataAccessException.class);
        assertThat(count("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = current_schema()"
                + " AND table_name = 'attempt_grade_adjustments' AND column_name = 'delivery_status'")).isZero();
    }

    @Test
    void theDatabaseRefusesADuplicateRevisionAndOutOfRangeValues() {
        String attempt = announcedAttempt();
        service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));

        assertThatThrownBy(() -> insertRaw(attempt, 2, "80.00", REASON, null)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRaw(attempt, 1, "80.00", REASON, null)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRaw(attempt, 3, "100.01", REASON, null))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRaw(attempt, 3, "80.00", "", null)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRaw(attempt, 3, "80.00", REASON, UUID.randomUUID()))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aGlobalPlanPublicationCanBeRectifiedWithoutALegacyInternalCorrectionOwner() {
        var plan = planFixture(true);
        var adjusted = service.adjust(plan.attempt(), PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false));
        assertThat(adjusted.correctionId()).isEqualTo(plan.run());
        assertThat(adjusted.previousQuality()).isEqualByComparingTo("94.90");
        assertThat(service.view(plan.attempt()).currentQuality()).isEqualByComparingTo("80");
        assertThat(jdbc.queryForObject("SELECT automatic_grade FROM grading_plan_publications WHERE run_id=?", BigDecimal.class, plan.run()))
                .isEqualByComparingTo("94.90");
        assertThat(jdbc.queryForObject("SELECT quality FROM attempt_published_grades WHERE attempt_id=?", BigDecimal.class, plan.attempt()))
                .isEqualByComparingTo("94.90");
        assertThat(count("SELECT count(*) FROM llm_grading_inferences WHERE attempt_id=?", plan.attempt())).isZero();
    }

    @Test
    void aPlanAttemptClosedWithFailedMinimumsStoresASealedWaiverAndALaterRevisionWithoutIt() {
        var plan = planFixture(true);
        assertThat(jdbc.queryForObject("SELECT required_minimums_met FROM attempt_published_grades WHERE attempt_id=?",
                Boolean.class, plan.attempt())).isFalse();

        var waived = service.adjust(plan.attempt(), PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, true));
        service.adjust(plan.attempt(), PROFESSOR, new AdjustCommand(new BigDecimal("85.00"), REASON, null, false));

        assertThat(jdbc.queryForList("SELECT minimums_waived FROM attempt_grade_adjustments WHERE attempt_id=?"
                + " ORDER BY grade_revision", Boolean.class, plan.attempt())).containsExactly(true, false);
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_grade_adjustments SET minimums_waived = false WHERE id = ?",
                waived.adjustmentId())).isInstanceOf(DataAccessException.class);
        var view = service.view(plan.attempt());
        assertThat(view.requiredMinimumsMet()).isFalse();
        assertThat(view.adjustments()).extracting(GradeAdjustment::minimumsWaived).containsExactly(false, true);
    }

    @Test
    void anAttemptAnnouncedWithoutAMinimumFactCannotWaiveMinimums() {
        String attempt = announcedAttempt();

        assertThatThrownBy(() -> service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON,
                null, true))).isInstanceOf(GradeAdjustmentValidationException.class);
        assertThat(service.view(attempt).requiredMinimumsMet()).isNull();
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = ?", attempt)).isZero();
    }

    @Test
    void aPlanAttemptClosedAsACompilationFailureIsAdjustedFromItsAnnouncedZero() {
        var closed = compilationClosureFixture("STUDENT_NO_COMPILE");
        assertThat(service.view(closed.attempt()).currentQuality()).isEqualByComparingTo("0.00");

        var adjusted = service.adjust(closed.attempt(), PROFESSOR,
                new AdjustCommand(new BigDecimal("60.00"), REASON, null, false));

        assertThat(adjusted.gradeRevision()).isEqualTo(2);
        assertThat(adjusted.previousQuality()).isEqualByComparingTo("0.00");
        assertThat(adjusted.correctionId()).isEqualTo(closed.run());
        assertThat(service.view(closed.attempt()).currentQuality()).isEqualByComparingTo("60.00");
        assertThat(count("SELECT count(*) FROM grading_plan_publications WHERE attempt_id=?", closed.attempt())).isZero();
    }

    @Test
    void aPinnedNoCompileThatIsNotAStudentCompilationFailureIsNotAnAdjustmentSource() {
        var closed = compilationClosureFixture("ENVIRONMENT_COMPILE_ERROR");

        assertThatThrownBy(() -> service.adjust(closed.attempt(), PROFESSOR,
                new AdjustCommand(new BigDecimal("60.00"), REASON, null, false)))
                .isInstanceOf(GradeAdjustmentConflictException.class);
        assertThat(count("SELECT count(*) FROM attempt_grade_adjustments WHERE attempt_id=?", closed.attempt())).isZero();
    }

    @Test
    void aPinnedCompilationClosureWithAPlanRunIsNotAnAdjustmentSource() {
        var closed = compilationClosureFixture("STUDENT_NO_COMPILE");
        UUID execution = UUID.randomUUID();
        UUID plan = jdbc.queryForObject("SELECT plan_version_id FROM grading_plan_attempt_pins WHERE attempt_id=?",
                UUID.class, closed.attempt());
        jdbc.update("INSERT INTO executions (execution_id,attempt_id,type,status,creation_datetime,cheating_suspected) "
                + "VALUES (?,?,'SUBMIT','DONE',now(),false)", execution, closed.attempt());
        jdbc.update("INSERT INTO grading_plan_runs (run_id,attempt_id,plan_version_id,execution_id,submitted_sha,state,created_at) "
                + "VALUES (?,?,?,?,?,'WAITING',now())", UUID.randomUUID(), closed.attempt(), plan, execution, "c".repeat(40));

        assertThatThrownBy(() -> service.adjust(closed.attempt(), PROFESSOR,
                new AdjustCommand(new BigDecimal("60.00"), REASON, null, false)))
                .isInstanceOf(GradeAdjustmentConflictException.class);
    }

    @Test
    void anUnpublishedPlanNeverUsesAnInternalComponentForItsGradeHistoryOrRectification() {
        var plan = planFixture(false);
        assertThatThrownBy(() -> service.adjust(plan.attempt(), PROFESSOR, new AdjustCommand(new BigDecimal("80.00"), REASON, null, false)))
                .isInstanceOf(GradeAdjustmentConflictException.class);
        assertThat(service.view(plan.attempt()).currentQuality()).isNull();
        assertThat(count("SELECT count(*) FROM attempt_grade_adjustments WHERE attempt_id=?", plan.attempt())).isZero();
    }

    @Test
    void aRecalculationRevisionIsStoredWithItsOriginAndStaysSealed() {
        String attempt = attemptWithMode("AUTOMATIC");
        String challenge = jdbc.queryForObject("SELECT practical_challenge_id FROM attempts WHERE attempt_id=?",
                String.class, attempt);
        UUID plan = UUID.randomUUID();
        UUID recalculation = UUID.randomUUID();
        jdbc.update("INSERT INTO grading_plan_versions (plan_version_id,challenge_id,version,document_content,content_hash,"
                + "adapter_policy_version,created_by,created_at) VALUES (?,?,1,'{}',?,'test','teacher',now())",
                plan, challenge, "b".repeat(64));
        jdbc.update("INSERT INTO grading_recalculations (id,challenge_id,plan_version_id,requested_by,reason,status,"
                + "affected_count,created_at) VALUES (?,?,?,'teacher','new weights','RUNNING',1,now())",
                recalculation, challenge, plan);

        GradeAdjustment stored = service.appendRevision(attempt, PROFESSOR,
                new AttemptGradeAdjustmentService.Base(Optional.empty(), CORRECTED, CORRECTION),
                new AttemptGradeAdjustmentService.Revision(new BigDecimal("75.00"), REASON, null,
                        GradeAdjustmentOrigin.RECALCULATION, recalculation, false));

        assertThat(jdbc.queryForObject("SELECT origin FROM attempt_grade_adjustments WHERE id = ?", String.class,
                stored.adjustmentId())).isEqualTo("RECALCULATION");
        assertThat(jdbc.queryForObject("SELECT recalculation_id FROM attempt_grade_adjustments WHERE id = ?",
                UUID.class, stored.adjustmentId())).isEqualTo(recalculation);
        assertThat(jdbc.queryForObject("SELECT minimums_waived FROM attempt_grade_adjustments WHERE id = ?",
                Boolean.class, stored.adjustmentId())).isFalse();
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_grade_adjustments SET origin = 'MANUAL' WHERE id = ?",
                stored.adjustmentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM attempt_grade_adjustments WHERE id = ?",
                stored.adjustmentId())).isInstanceOf(DataAccessException.class);
    }

    @Test
    void criterionSnapshotRoundtripsBothKindsPreservesTwelveDecimalsAndFindsLatestCriteriaRevision() {
        String attempt = announcedAttempt();
        UUID rev2Id = UUID.randomUUID();
        var criterionA = new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "crit-a", "Criterion A",
                new BigDecimal("33.333333333333"), new BigDecimal("33.333333333333"), new BigDecimal("80.00"),
                new BigDecimal("26.666666666666"), new BigDecimal("60.00"), true, false, true, "NON_DETERMINISTIC",
                null);
        var criterionB = new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "crit-b", "Criterion B",
                new BigDecimal("66.666666666667"), new BigDecimal("66.666666666667"), new BigDecimal("40.00"),
                new BigDecimal("26.666666666667"), new BigDecimal("50.00"), false, false, false, "DETERMINISTIC", null);
        var criterionC = new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "crit-c", "Criterion C",
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, true, false,
                "DETERMINISTIC", null);
        GradeAdjustment rev2 = new GradeAdjustment(rev2Id, attempt, 2, CORRECTED, new BigDecimal("53.33"), REASON,
                PROFESSOR, Instant.parse("2026-11-18T10:00:00Z"), CORRECTION, null, GradeAdjustmentOrigin.MANUAL, null,
                false, false, true, List.of(criterionC, criterionA, criterionB));
        repository.insert(rev2);

        GradeAdjustment rev3Global = new GradeAdjustment(UUID.randomUUID(), attempt, 3, new BigDecimal("53.33"),
                new BigDecimal("75.00"), REASON, PROFESSOR, Instant.parse("2026-11-18T10:05:00Z"), CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, false);
        repository.insert(rev3Global);

        GradeAdjustment latest = repository.findLatest(attempt).orElseThrow();
        assertThat(latest.gradeRevision()).isEqualTo(3);
        assertThat(latest.criteriaRevision()).isFalse();
        assertThat(latest.requiredMinimumsMet()).isNull();
        assertThat(latest.criteria()).isEmpty();

        GradeAdjustment latestCriteria = repository.findLatestCriteriaRevision(attempt).orElseThrow();
        assertThat(latestCriteria.adjustmentId()).isEqualTo(rev2Id);
        assertThat(latestCriteria.gradeRevision()).isEqualTo(2);
        assertThat(latestCriteria.criteriaRevision()).isTrue();
        assertThat(latestCriteria.requiredMinimumsMet()).isFalse();
        assertThat(latestCriteria.criteria()).extracting(GradeAdjustmentCriterion::criterionId)
                .containsExactly("crit-a", "crit-b", "crit-c");
        GradeAdjustmentCriterion loadedA = latestCriteria.criteria().get(0);
        assertThat(loadedA.weight()).isEqualByComparingTo("33.333333333333");
        assertThat(loadedA.weight().scale()).isEqualTo(12);
        assertThat(loadedA.effectiveWeight()).isEqualByComparingTo("33.333333333333");
        assertThat(loadedA.contribution()).isEqualByComparingTo("26.666666666666");
        assertThat(loadedA.contribution().scale()).isEqualTo(12);
        assertThat(loadedA.minimumMet()).isTrue();
        assertThat(loadedA.edited()).isTrue();
        assertThat(loadedA.capped()).isNull();
        assertThat(latestCriteria.criteria().get(1).minimumMet()).isFalse();
        assertThat(latestCriteria.criteria().get(2).minimum()).isNull();
        assertThat(latestCriteria.criteria().get(2).minimumMet()).isNull();
        assertThat(latestCriteria.criteria().get(2).notApplicable()).isTrue();

        List<GradeAdjustment> history = repository.findAll(attempt);
        assertThat(history).extracting(GradeAdjustment::gradeRevision).containsExactly(3, 2);
        assertThat(history.get(0).criteria()).isEmpty();
        assertThat(history.get(1).criteria()).hasSize(3);

        String dimensionAttempt = announcedAttempt();
        UUID dimRevId = UUID.randomUUID();
        var correctness = new GradeAdjustmentCriterion(GradeAdjustmentKind.DIMENSION, "CORRECTNESS", "Correctness",
                new BigDecimal("60.00"), new BigDecimal("60.00"), new BigDecimal("40.00"), new BigDecimal("24.00"),
                null, null, false, true, "NON_DETERMINISTIC", false);
        var style = new GradeAdjustmentCriterion(GradeAdjustmentKind.DIMENSION, "STYLE", "Style",
                new BigDecimal("40.00"), new BigDecimal("40.00"), new BigDecimal("90.00"), BigDecimal.ZERO,
                null, null, false, false, "DETERMINISTIC", true);
        repository.insert(new GradeAdjustment(dimRevId, dimensionAttempt, 2, CORRECTED, new BigDecimal("24.00"), REASON,
                PROFESSOR, Instant.parse("2026-11-18T10:10:00Z"), CORRECTION, null, GradeAdjustmentOrigin.MANUAL, null,
                false, null, true, List.of(style, correctness)));

        GradeAdjustment loadedDim = repository.findLatestCriteriaRevision(dimensionAttempt).orElseThrow();
        assertThat(loadedDim.requiredMinimumsMet()).isNull();
        assertThat(loadedDim.criteria()).extracting(GradeAdjustmentCriterion::criterionId)
                .containsExactly("CORRECTNESS", "STYLE");
        assertThat(loadedDim.criteria().get(0).kind()).isEqualTo(GradeAdjustmentKind.DIMENSION);
        assertThat(loadedDim.criteria().get(0).capped()).isFalse();
        assertThat(loadedDim.criteria().get(1).capped()).isTrue();
    }

    @Test
    void criterionRowsCannotBeUpdatedOrDeletedAndConstraintsRejectInvalidShapes() {
        String attempt = announcedAttempt();
        UUID revId = UUID.randomUUID();
        var criterion = new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "crit-1", "Criterion 1",
                new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("80.00"), new BigDecimal("80.00"),
                new BigDecimal("60.00"), true, false, true, "NON_DETERMINISTIC", null);
        repository.insert(new GradeAdjustment(revId, attempt, 2, CORRECTED, new BigDecimal("80.00"), REASON,
                PROFESSOR, Instant.parse("2026-11-18T10:15:00Z"), CORRECTION, null, GradeAdjustmentOrigin.MANUAL, null,
                false, true, true, List.of(criterion)));

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE attempt_grade_adjustment_criteria SET score = 100 WHERE adjustment_id = ? AND criterion_id = ?",
                revId, "crit-1")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM attempt_grade_adjustment_criteria WHERE adjustment_id = ?", revId))
                .isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject(
                "SELECT score FROM attempt_grade_adjustment_criteria WHERE adjustment_id = ? AND criterion_id = ?",
                BigDecimal.class, revId, "crit-1")).isEqualByComparingTo("80.00");
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustment_criteria WHERE adjustment_id = ?", revId))
                .isEqualTo(1);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_grade_adjustment_criteria (adjustment_id, criterion_id, kind, weight,
                    effective_weight, score, contribution, not_applicable, edited, capped)
                VALUES (?, 'crit-capped', 'CRITERION', 10, 10, 50, 5, false, false, true)
                """, revId)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_grade_adjustment_criteria (adjustment_id, criterion_id, kind, weight,
                    effective_weight, score, contribution, minimum, not_applicable, edited)
                VALUES (?, 'CORRECTNESS', 'DIMENSION', 10, 10, 50, 5, 50, false, false)
                """, revId)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_grade_adjustment_criteria (adjustment_id, criterion_id, kind, weight,
                    effective_weight, score, contribution, not_applicable, edited)
                VALUES (?, 'UNKNOWN_DIM', 'DIMENSION', 10, 10, 50, 5, false, false)
                """, revId)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void transactionRollbackRevertsBothParentAdjustmentAndCriterionRows() {
        String attempt = announcedAttempt();
        UUID revId = UUID.randomUUID();
        var criterion = new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "crit-rollback", "Rollback",
                new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("85.00"), new BigDecimal("85.00"),
                null, null, false, true, "NON_DETERMINISTIC", null);
        GradeAdjustment adjustment = new GradeAdjustment(revId, attempt, 2, CORRECTED, new BigDecimal("85.00"),
                REASON, PROFESSOR, Instant.parse("2026-11-18T10:20:00Z"), CORRECTION, null,
                GradeAdjustmentOrigin.MANUAL, null, false, null, true, List.of(criterion));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            repository.insert(adjustment);
            status.setRollbackOnly();
        });

        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE id = ?", revId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustment_criteria WHERE adjustment_id = ?", revId))
                .isZero();
        assertThat(repository.findLatest(attempt)).isEmpty();
    }

    private PlanFixture planFixture(boolean published) {
        String attempt = attemptWithMode("AUTOMATIC", false);
        String challenge = jdbc.queryForObject("SELECT practical_challenge_id FROM attempts WHERE attempt_id=?", String.class, attempt);
        UUID plan = UUID.randomUUID();
        UUID execution = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        jdbc.update("INSERT INTO grading_plan_versions (plan_version_id,challenge_id,version,document_content,content_hash,"
                + "adapter_policy_version,created_by,created_at) VALUES (?,?,1,'{}',?,'test','teacher',now())", plan, challenge, "a".repeat(64));
        jdbc.update("INSERT INTO grading_plan_attempt_pins (attempt_id,challenge_id,plan_version_id,created_at) VALUES (?,?,?,now())",
                attempt, challenge, plan);
        jdbc.update("INSERT INTO executions (execution_id,attempt_id,type,status,creation_datetime,cheating_suspected) "
                + "VALUES (?,?,'SUBMIT','DONE',now(),false)", execution, attempt);
        jdbc.update("INSERT INTO grading_plan_runs (run_id,attempt_id,plan_version_id,execution_id,submitted_sha,state,created_at) "
                + "VALUES (?,?,?,?,?,?,now())", run, attempt, plan, execution, "a".repeat(40), published ? "PUBLISHED" : "WAITING");
        if (published) {
            jdbc.update("INSERT INTO grading_plan_publications (run_id,attempt_id,plan_version_id,automatic_grade,result_content,published_at) "
                    + "VALUES (?,?,?,94.90,'{}',now())", run, attempt, plan);
            jdbc.update("INSERT INTO llm_grading_feedback (feedback_id,attempt_id,grade,grade_details,published_content,revision,published_at,plan_run_id) "
                    + "VALUES (?,?,94.90,'[]','{}',1,now(),?)", run, attempt, run);
            new PublishedGradeStore(jdbc).recordFirst(attempt, EngineCorrectionStatus.COMPLETED, new BigDecimal("94.90"), run, false);
        }
        return new PlanFixture(attempt, run);
    }

    private record PlanFixture(String attempt, UUID run) { }

    /**
     * A plan attempt whose delivery did not compile: pinned, with no plan run or publication, and closed by the
     * plan compilation closure, which announces the NO_COMPILE correction as 0.00.
     * @param reason the reason the stored NO_COMPILE correction carries
     * @return the attempt and its NO_COMPILE correction
     */
    private PlanFixture compilationClosureFixture(String reason) {
        String attempt = attemptWithMode("AUTOMATIC", false);
        String challenge = jdbc.queryForObject("SELECT practical_challenge_id FROM attempts WHERE attempt_id=?", String.class, attempt);
        UUID plan = UUID.randomUUID();
        UUID correction = UUID.randomUUID();
        jdbc.update("INSERT INTO grading_plan_versions (plan_version_id,challenge_id,version,document_content,content_hash,"
                + "adapter_policy_version,created_by,created_at) VALUES (?,?,1,'{}',?,'test','teacher',now())", plan, challenge, "b".repeat(64));
        jdbc.update("INSERT INTO grading_plan_attempt_pins (attempt_id,challenge_id,plan_version_id,created_at) VALUES (?,?,?,now())",
                attempt, challenge, plan);
        jdbc.update("INSERT INTO engine_corrections (engine_correction_id, attempt_id, evaluation_profile_id, status, "
                + "reason, evidence_only, creation_datetime) SELECT ?, ?, evaluation_profile_id, 'NO_COMPILE', ?, false, "
                + "now() FROM evaluation_profiles LIMIT 1", correction, attempt, reason);
        new PublishedGradeStore(jdbc).recordFirst(attempt, EngineCorrectionStatus.NO_COMPILE, BigDecimal.ZERO.setScale(2),
                correction, null);
        return new PlanFixture(attempt, correction);
    }

    private Callable<GradeAdjustment> racingAdjustment(String attempt, CountDownLatch start, String quality) {
        return () -> {
            start.await();
            return service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal(quality), REASON, null, false));
        };
    }

    private void insertRaw(String attempt, int revision, String quality, String reason, UUID codeReview) {
        jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, quality, reason,"
                + " performed_by, confirmed_at, correction_id, code_review_id)"
                + " VALUES (?, ?, ?, ?, ?, ?, now(), ?, ?)", UUID.randomUUID(), attempt, revision,
                new BigDecimal(quality), reason, PROFESSOR, CORRECTION, codeReview);
    }

    @Test
    void twoCriteriaAdjustmentsDecidedOnTheSameRevisionAppendOnlyOne() throws Exception {
        String attempt = announcedAttempt();
        List<GradeAdjustmentCriterion> baselineRows = List.of(
                new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "c1", "Correctness",
                        new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("70"),
                        new BigDecimal("70.00"), new BigDecimal("60"), Boolean.TRUE, false, false,
                        "NON_DETERMINISTIC", null));
        when(baselineProvider.original(attempt, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, baselineRows, null)));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<GradeAdjustment>> writes = IntStream.range(0, 2).mapToObj(index -> pool.submit(() -> {
                start.await();
                return service.adjustIfCurrent(attempt, PROFESSOR, new CriteriaCommand(
                        null, List.of(new CriterionScoreEdit("c1", new BigDecimal("8" + index))), null,
                        REASON, null, false, 1), 1);
            })).toList();
            start.countDown();
            int stale = 0;
            int stored = 0;
            for (Future<GradeAdjustment> write : writes) {
                try {
                    assertThat(write.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();
                    stored++;
                } catch (java.util.concurrent.ExecutionException failure) {
                    assertThat(failure.getCause()).isInstanceOfSatisfying(GradeAdjustmentStaleException.class,
                            ex -> assertThat(ex.currentRevision()).isEqualTo(2));
                    stale++;
                }
            }
            assertThat(stored).isEqualTo(1);
            assertThat(stale).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustments WHERE attempt_id = ?", attempt))
                .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM attempt_grade_adjustment_criteria c"
                + " JOIN attempt_grade_adjustments a ON a.id = c.adjustment_id WHERE a.attempt_id = ?", attempt))
                .isEqualTo(1);
    }

    @Test
    void criterionAdjustmentPersistsSnapshotAndInheritsMinimumsAcrossGlobalRevision() {
        String attempt = announcedAttempt();
        List<GradeAdjustmentCriterion> baselineRows = List.of(
                new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "c1", "Correctness",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("50"),
                        new BigDecimal("30.00"), new BigDecimal("60"), Boolean.FALSE, false, false,
                        "NON_DETERMINISTIC", null),
                new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("50"),
                        new BigDecimal("20.00"), new BigDecimal("50"), Boolean.TRUE, false, false,
                        "DETERMINISTIC", null));
        when(baselineProvider.original(attempt, CORRECTION))
                .thenReturn(Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, baselineRows, null)));

        GradeAdjustment rev2 = service.adjustCriteria(attempt, PROFESSOR, new CriteriaCommand(
                null, List.of(new CriterionScoreEdit("c1", new BigDecimal("75"))), null, REASON, null, false, 1));
        assertThat(rev2.quality()).isEqualByComparingTo("65.00");
        assertThat(rev2.requiredMinimumsMet()).isTrue();

        service.adjust(attempt, PROFESSOR, new AdjustCommand(new BigDecimal("70.00"), "Global bump", null, false));
        var view = service.view(attempt);
        assertThat(view.currentRevision()).isEqualTo(3);
        assertThat(view.requiredMinimumsMet()).isTrue();
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    /** Spring wiring of the service on a migrated PostgreSQL; the base correction is a stub of JPA. */
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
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
        DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        AttemptGradeAdjustmentRepository adjustmentRepository(JdbcTemplate template) {
            return new AttemptGradeAdjustmentRepository(template);
        }

        @Bean
        EngineCorrectionJpaRepository correctionRepository() {
            EngineCorrectionJpaRepository corrections = mock(EngineCorrectionJpaRepository.class);
            EngineCorrectionEntity base = EngineCorrectionEntity.builder().id(CORRECTION).quality(CORRECTED)
                    .status(EngineCorrectionStatus.COMPLETED).build();
            when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(anyString(),
                    eq(EngineCorrectionStatus.PARTIAL))).thenReturn(Optional.of(base));
            when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(INLINE_ATTEMPT,
                    EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
            return corrections;
        }

        @Bean
        GradeAdjustmentBaselineProvider baselineProvider() {
            return mock(GradeAdjustmentBaselineProvider.class);
        }

        @Bean
        AttemptGradeAdjustmentService service(AttemptGradeAdjustmentRepository repository,
                EngineCorrectionJpaRepository corrections, GradeAdjustmentBaselineProvider baselineProvider) {
            return new AttemptGradeAdjustmentService(repository, corrections, Clock.systemUTC(),
                    mock(EventPublisher.class), baselineProvider, true);
        }
    }

    private String attemptWithMode(String mode) {
        return attemptWithMode(mode, true);
    }

    private String attemptWithMode(String mode, boolean announced) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version,organization_id) "
                + "VALUES (?, ?, 'test', 'https://example.invalid', 'sha', now(), 1, ?)", challenge, type,
                TEST_ORGANIZATION_ID);
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                + "grading_mode, organization_id) VALUES (?, ?, 'https://example.invalid/attempt', now(), ?, ?)",
                attempt, challenge, mode, TEST_ORGANIZATION_ID);
        if (announced) {
            announce(attempt, EngineCorrectionStatus.COMPLETED, CORRECTED);
        }
        return attempt;
    }

    /** An attempt whose automatic correction was announced to the Motor with {@link #CORRECTED}. */
    private String announcedAttempt() {
        String attempt = UUID.randomUUID().toString();
        announce(attempt, EngineCorrectionStatus.COMPLETED, CORRECTED);
        return attempt;
    }

    private void announce(String attempt, EngineCorrectionStatus status, BigDecimal quality) {
        new PublishedGradeStore(jdbc).recordFirst(attempt, status, quality, CORRECTION, null);
    }
}

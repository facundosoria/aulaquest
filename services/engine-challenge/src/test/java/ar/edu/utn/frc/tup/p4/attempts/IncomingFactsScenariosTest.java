package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventProducers;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceRowEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionConflictEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceRowRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionConflictRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import tools.jackson.databind.JsonNode;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardEligibility;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReevaluationPreviewService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResultPropagationRecorder;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import ar.edu.utn.frc.tup.p4.attempts.model.AccountingAdjustmentAmounts;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import static org.awaitility.Awaitility.await;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer;
import ar.edu.utn.frc.tup.p4.attempts.service.AiEvaluationStates;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptAiEvaluationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptAiEvaluationRepository;
import org.springframework.test.util.AopTestUtils;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

/** PostgreSQL parity scenarios for the isolated incoming-facts implementation. */
@SpringBootTest(classes = {IncomingFactsScenariosTest.Persistence.class,
        IncomingFactsScenariosTest.NewServices.class}, properties = {
            "app.practical-challenge.reconciliation.enabled=true",
            "app.theoretical-challenge.reconciliation.enabled=true",
            "spring.jpa.show-sql=false"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IncomingFactsScenariosTest extends IncomingFactsScenarios {
    @MockitoBean CourseAccessClient courseAccessClient;
    @MockitoBean
    CourseParametersProvider parameters;
    @Autowired
    ApplicationContext context;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    AttemptFactTransitions transitions;
    @Autowired
    AttemptGradeRectification rectifications;
    @Autowired
    AttemptReevaluationPreviewService reevaluationPreview;
    @MockitoSpyBean
    AttemptRewardEligibility rewardEligibility;
    @Autowired
    AttemptCriterionScoreRepository criterionScores;
    @Autowired
    AttemptExperienceRowRepository experienceRows;
    @Autowired
    MeterRegistry meterRegistry;
    @Autowired
    TransactionTemplate txTemplate;
    @Autowired
    EntityManager entityManager;
    @Autowired
    AttemptGradeRevisionRepository gradeRevisions;
    @Autowired
    AttemptGradeRevisionConflictRepository revisionConflicts;
    @Autowired
    AttemptResultPropagationRepository propagations;
    @Autowired
    AttemptReversalRepository reversals;
    @Autowired
    RectificationPublication publication;
    @Autowired
    AttemptLiquidationConfirmationRepository confirmations;
    @Autowired
    AccountingSettlementRecorder settlements;

    private static final String AUDIT_TWO = "21ad286b-2adc-4e32-931a-df5572b664c7";
    private static final String AUDIT_THREE = "6f1c2a4e-8d3b-4c5a-9e7f-0b1d2c3e4f50";
    private static final String AUDIT_FOUR = "7a2d3b5f-9e4c-4d6b-8f80-1c2e3d4f5a61";
    private static final String TECHNICAL_FAILURE = "TECHNICAL_FAILURE";
    @Autowired
    PracticalAttemptRecovery practicalRecovery;
    @Autowired
    TheoreticalAttemptRecovery theoreticalRecovery;
    @Autowired
    ContentConfirmation contentConfirmation;
    @Autowired
    PracticalAttemptFactReader practicalFacts;
    @Autowired
    TheoreticalAttemptFactReader theoreticalFacts;
    @MockitoSpyBean
    AttemptClosureEventAssembler eventAssembler;
    @MockitoSpyBean
    AttemptResultPropagationRecorder propagationRecorder;

    @Override
    void applyFinalization(UUID eventId, AttemptFixture attempt, Instant submittedAt, ChallengeType type) {
        transitions.applyFinalization(eventId, attempt.attemptId(), submittedAt, type);
    }

    @Override
    void correctAttempt(UUID eventId, AttemptFixture attempt, String status, BigDecimal quality,
            ChallengeType type) {
        transitions.correctAttempt(eventId, attempt.attemptId(), new CorrectionFact(status, quality), type);
    }

    @Override
    void reconcilePractical() {
        practicalRecovery.reconcile();
    }

    @Override
    void reconcileTheoretical() {
        theoreticalRecovery.reconcile();
    }

    @Override
    void makeCompletionFail() {
        doThrow(new IllegalStateException("event assembly failed")).when(eventAssembler)
                .completed(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(),
                        ArgumentMatchers.any(), ArgumentMatchers.any());
    }

    @Override
    void clearCompletionFailure() {
        Mockito.reset(eventAssembler);
    }

    @Test
    void silentWaitDoesNotCloseAnAnnouncementCommittedWhileItWaitedForTheLock() throws Exception {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("80"), ChallengeType.PRACTICAL);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setStatus(AttemptStatus.SUBMITTED);
        attempt.setAiEvaluationPending(true);
        attempts.saveAndFlush(attempt);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<Boolean> closing = new TransactionTemplate(transactionManager).execute(tx -> {
                attempts.findByIdForUpdate(fixture.attemptId()).orElseThrow();
                Future<Boolean> result = executor.submit(() -> context.getBean(AttemptRewardFinalizer.class)
                        .finalizeSilentWait(fixture.attemptId(), LocalDateTime.MAX));
                awaitBlockedTransaction();
                context.getBean(AttemptAiEvaluationRepository.class).saveAndFlush(AttemptAiEvaluationEntity.builder()
                        .sourceEventId(UUID.randomUUID()).attemptId(fixture.attemptId())
                        .sourceEventType(AiEvaluationStates.SCORE_DEFERRED).courseCohortId(COURSE_ID)
                        .learnerId(STUDENT_ID).receivedAt(LocalDateTime.ofInstant(SUBMITTED_AT, ZoneOffset.UTC)).build());
                return result;
            });
            assertThat(Objects.requireNonNull(closing).get(5, TimeUnit.SECONDS)).isFalse();
        }
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
    }

    @Test
    void concurrentFinancialAnswersKeepTheFirstCommittedTerminalOutcome() throws Exception {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
        UUID eventId = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId()).getFirst().getEventId();
        UUID answer = UUID.randomUUID();
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<?> rejecting = new TransactionTemplate(transactionManager).execute(tx -> {
                propagations.findByEventIdForUpdate(eventId).orElseThrow();
                Future<?> result = executor.submit(() -> publication.recordRejected(UUID.randomUUID(), eventId,
                        fixture.attemptId(), STUDENT_ID, COURSE_ID, 2, "ATTEMPT_NOT_SETTLED"));
                awaitBlockedTransaction();
                publication.recordAdjusted(answer, eventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                new AccountingAdjustmentAmounts(BigDecimal.ZERO, BigDecimal.ZERO, null));
                return result;
            });
            assertThatThrownBy(() -> Objects.requireNonNull(rejecting).get(5, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
        }
        AttemptResultPropagationEntity row = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())
                .getFirst();
        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.ADJUSTED);
        assertThat(row.getOutcomeEventId()).isEqualTo(answer);
    }

    private void awaitBlockedTransaction() {
        await().atMost(Duration.ofSeconds(5)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'",
                Integer.class) > 0);
    }

    @ParameterizedTest
    @EnumSource(GradingMode.class)
    void automaticDeadlineUsesThePinnedVersionGradingMode(GradingMode mode) {
        AttemptFixture theoretical = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        setVersionGradingMode(theoretical, mode);
        assertThat(attempts.isAutomaticTheoreticalCorrection(theoretical.attemptId()))
                .isEqualTo(mode == GradingMode.AUTOMATIC);
        AttemptFixture practical = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        setVersionGradingMode(practical, mode);
        assertThat(attempts.isAutomaticTheoreticalCorrection(practical.attemptId())).isFalse();
    }

    @Test
    void expiredPartialRevisionPublishesAgainstTheAbortedClosure() throws Exception {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setStatus(AttemptStatus.FAILED);
        attempt.setClosureReason("EXPIRED");
        attempt.setCoins(BigDecimal.ZERO);
        attempt.setExperience(0);
        attempts.saveAndFlush(attempt);
        OutboxEventEntity closure = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                fixture.attemptId(), ChallengeEventTypes.CHALLENGE_COMPLETED).orElseThrow();
        closure.setEventType(ChallengeEventTypes.CHALLENGE_ABORTED);
        outbox.saveAndFlush(closure);
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        AttemptResultPropagationEntity row = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())
                .getFirst();
        assertThat(row.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(row.getClosureEventId()).isEqualTo(closure.getId());
        JsonNode payload = new ObjectMapper().readTree(outbox.findById(row.getEventId()).orElseThrow().getPayload());
        assertThat(payload.at("/payload/closure_event_id").asText()).isEqualTo(closure.getId().toString());
        assertThat(payload.at("/payload/score").asInt()).isEqualTo(80);
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
    }

    @Test
    void rectificationAndOutboxRollBackTogether() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
            assertThat(outbox.findByAggregateId(fixture.attemptId())).hasSize(2);
            tx.setRollbackOnly();
        });
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getScore()).isEqualByComparingTo("40");
        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @Test
    void migrationKeepsLegacyHeldRowsPendingUntilTheirClosureIsConfirmed() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
        AttemptResultPropagationEntity row = legacyHeld(fixture);
        AttemptFixture orphanFixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), orphanFixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(orphanFixture, 2, "40", "80", AUDIT_TWO));
        AttemptResultPropagationEntity orphan = legacyHeld(orphanFixture);
        outbox.findByAggregateId(orphanFixture.attemptId()).forEach(outbox::delete);

        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V142__enqueue_held_rectifications.sql"))
                .execute(Objects.requireNonNull(jdbc.getDataSource()));

        AttemptResultPropagationEntity pending = propagations.findById(row.getId()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(AttemptResultPropagationEntity.AWAITING_SETTLEMENT);
        assertThat(pending.getClosureEventId()).isNotNull();
        assertThat(pending.getEventId()).isNull();
        // Without a recoverable closure the row is left unresolved for an operator, never published.
        AttemptResultPropagationEntity unresolved = propagations.findById(orphan.getId()).orElseThrow();
        assertThat(unresolved.getStatus()).isEqualTo(AttemptResultPropagationEntity.HELD);
        assertThat(unresolved.getEventId()).isNull();

        settlements.record(UUID.randomUUID(), pending.getClosureEventId(), fixture.attemptId(), STUDENT_ID,
                COURSE_ID);

        AttemptResultPropagationEntity released = propagations.findById(row.getId()).orElseThrow();
        assertThat(released.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(outbox.findById(released.getEventId())).isPresent();
    }

    @Test
    void notSettledAdjustmentIsPublishedAgainWhenItsClosureIsConfirmed() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
        AttemptResultPropagationEntity row = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())
                .getFirst();
        UUID rejectedEventId = row.getEventId();

        publication.recordRejected(UUID.randomUUID(), rejectedEventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                RectificationPublication.ATTEMPT_NOT_SETTLED);
        assertThat(propagations.findById(row.getId()).orElseThrow().getStatus())
                .isEqualTo(AttemptResultPropagationEntity.AWAITING_SETTLEMENT);

        settlements.record(UUID.randomUUID(), row.getClosureEventId(), fixture.attemptId(), STUDENT_ID, COURSE_ID);

        AttemptResultPropagationEntity republished = propagations.findById(row.getId()).orElseThrow();
        assertThat(republished.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(republished.getEventId()).isNotEqualTo(rejectedEventId);
        JsonNode wire = new ObjectMapper().readTree(outbox.findById(republished.getEventId()).orElseThrow().getPayload());
        assertThat(wire.path("event_id").asText()).isEqualTo(republished.getEventId().toString());
        assertThat(wire.at("/payload/score").asInt()).isEqualTo(80);
    }

    @Test
    void technicalFailureAdjustmentIsPublishedAgainUnderANewEventIdAfterAWait() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
        AttemptResultPropagationEntity row = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())
                .getFirst();
        UUID rejectedEventId = row.getEventId();
        UUID answer = UUID.randomUUID();

        publication.recordRejected(answer, rejectedEventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                TECHNICAL_FAILURE);
        // A redelivered answer is the same rejection: it never publishes a second copy.
        publication.recordRejected(answer, rejectedEventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                TECHNICAL_FAILURE);

        AttemptResultPropagationEntity resent = propagations.findById(row.getId()).orElseThrow();
        assertThat(resent.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(resent.getEventId()).isNotEqualTo(rejectedEventId);
        assertThat(resent.getResultRevision()).isEqualTo(row.getResultRevision());
        assertThat(resent.getOutcomeReason()).isEqualTo(TECHNICAL_FAILURE);
        assertThat(resent.getTechnicalResends()).isEqualTo(1);
        OutboxEventEntity event = outbox.findById(resent.getEventId()).orElseThrow();
        assertThat(event.getPublishAt()).isEqualTo(LocalDateTime.ofInstant(SUBMITTED_AT, ZoneOffset.UTC).plusSeconds(60));
        JsonNode wire = new ObjectMapper().readTree(event.getPayload());
        assertThat(wire.path("event_id").asText()).isEqualTo(resent.getEventId().toString());
        assertThat(wire.at("/payload/result_revision").asInt()).isEqualTo(row.getResultRevision());
        assertThat(rectifiedEvents(fixture)).hasSize(2);
    }

    @Test
    void technicalFailureAdjustmentIsRejectedAfterThreeResends() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
        AttemptResultPropagationEntity row = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())
                .getFirst();

        UUID current = row.getEventId();
        for (int answer = 0; answer < 4; answer++) {
            publication.recordRejected(UUID.randomUUID(), current, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                    TECHNICAL_FAILURE);
            current = propagations.findById(row.getId()).orElseThrow().getEventId();
        }

        AttemptResultPropagationEntity rejected = propagations.findById(row.getId()).orElseThrow();
        assertThat(rejected.getStatus()).isEqualTo(AttemptResultPropagationEntity.REJECTED);
        assertThat(rejected.getOutcomeReason()).isEqualTo(TECHNICAL_FAILURE);
        assertThat(rejected.getTechnicalResends()).isEqualTo(3);
        LocalDateTime now = LocalDateTime.ofInstant(SUBMITTED_AT, ZoneOffset.UTC);
        assertThat(rectifiedEvents(fixture)).extracting(OutboxEventEntity::getPublishAt)
                .containsExactlyInAnyOrder(null, now.plusSeconds(60), now.plusSeconds(120), now.plusSeconds(240));
    }

    private List<OutboxEventEntity> rectifiedEvents(AttemptFixture fixture) {
        return outbox.findAll().stream()
                .filter(event -> ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED.equals(event.getEventType()))
                .filter(event -> fixture.attemptId().equals(event.getAggregateId()))
                .toList();
    }

    // A snapshot as the removed sweep left it: HELD, unpublished and possibly without its closure.
    private AttemptResultPropagationEntity legacyHeld(AttemptFixture fixture) {
        AttemptResultPropagationEntity row = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())
                .getFirst();
        outbox.deleteById(row.getEventId());
        row.setEventId(null);
        row.setReleasedAt(null);
        row.setStatus(AttemptResultPropagationEntity.HELD);
        row.setClosureEventId(null);
        return propagations.saveAndFlush(row);
    }

    @Test
    void aPendingCorrectionGainsItsConstraintOnceButAnAppliedResultNeverDoes() {
        var pending = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID event = UUID.randomUUID();
        transitions.correctAttempt(event, pending.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1),
                ChallengeType.PRACTICAL);
        assertThat(receipts.findById(event).orElseThrow().getRequiredMinimumsMet()).isNull();
        assertThat(receipts.findById(event).orElseThrow().isProcessed()).isFalse();

        // Rollout: the correction announced without a constraint now carries the original one.
        transitions.correctAttempt(event, pending.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, false),
                ChallengeType.PRACTICAL);
        assertThat(receipts.findById(event).orElseThrow().getRequiredMinimumsMet()).isFalse();
        assertThat(results.findByAttemptId(pending.attemptId())).isEmpty();
        assertThatThrownBy(() -> transitions.correctAttempt(event, pending.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, true),
                ChallengeType.PRACTICAL)).isInstanceOf(IllegalStateException.class);

        transitions.applyFinalization(UUID.randomUUID(), pending.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);
        assertThat(results.findByAttemptId(pending.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("95");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });

        var applied = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        UUID appliedEvent = UUID.randomUUID();
        transitions.correctAttempt(appliedEvent, applied.attemptId(),
                new CorrectionFact("COMPLETED", QUALITY), ChallengeType.PRACTICAL);
        assertThatThrownBy(() -> transitions.correctAttempt(appliedEvent, applied.attemptId(),
                new CorrectionFact("COMPLETED", QUALITY, null, 1, false), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempts.findById(applied.attemptId()).orElseThrow().getRequiredMinimumsMet()).isNull();
    }

    @Test
    void deferredMinimumConstraintSurvivesRestartAndKeepsTheOriginalHighGradeWithoutApproval() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID event = UUID.randomUUID();
        var fact = new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, false);
        transitions.correctAttempt(event, fixture.attemptId(), fact, ChallengeType.PRACTICAL);
        assertThat(receipts.findById(event).orElseThrow().getRequiredMinimumsMet()).isFalse();
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        try (AnnotationConfigApplicationContext restarted = freshContext(RestartPersistence.class, RestartedServices.class)) {
            restarted.getBean(AttemptFactTransitions.class).applyFinalization(
                    UUID.randomUUID(), fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);
        }
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getRequiredMinimumsMet()).isFalse();
            assertThat(attempt.getCorrectionId()).isEqualTo("global-plan-correction");
        });
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("95");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        assertThat(receipts.findById(event).orElseThrow().getQuality()).isEqualByComparingTo("94.90");
        String payload = businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload();
        JsonNode closure = new ObjectMapper().readTree(payload);
        assertThat(closure.at("/payload/result/required_minimums_met").booleanValue()).isFalse();
        assertThat(closure.at("/payload/result/status").asText()).isEqualTo("DISAPPROVE");
        assertThat(closure.at("/payload/resources/xp").asInt()).isZero();
        transitions.correctAttempt(event, fixture.attemptId(), fact, ChallengeType.PRACTICAL);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(), fact, ChallengeType.PRACTICAL);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
        assertThatThrownBy(() -> transitions.correctAttempt(event, fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, true), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getRequiredMinimumsMet()).isFalse();
        assertThatThrownBy(() -> transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, true), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> correctAttempt(UUID.randomUUID(), fixture, "COMPLETED",
                new BigDecimal("94.90"), ChallengeType.PRACTICAL)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void gradeOnlyRectificationPreservesTheMinimumVetoAndPublishesItWithTheRevisedResult() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, false), ChallengeType.PRACTICAL);
        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 2, "94.90", "99", AUDIT_TWO), ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("99");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        var snapshot = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId()).getFirst();
        JsonNode rectified = new ObjectMapper().readTree(snapshot.getPayload());
        assertThat(rectified.path("required_minimums_met").booleanValue()).isFalse();
        assertThat(rectified.path("status").asText()).isEqualTo("DISAPPROVE");
        assertThat(rectified.path("target_experience").asInt()).isZero();
        UUID closure = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(fixture.attemptId(),
                ChallengeEventTypes.CHALLENGE_COMPLETED).orElseThrow().getId();
        confirmations.save(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closure,
                fixture.attemptId(), SUBMITTED_AT));

        var released = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId()).getFirst();
        JsonNode wire = new ObjectMapper().readTree(outbox.findById(released.getEventId()).orElseThrow().getPayload());
        assertThat(wire.path("event_type").asText()).isEqualTo("CHALLENGE_RESULT_RECTIFIED");
        assertThat(wire.at("/payload/required_minimums_met").isBoolean()).isTrue();
        assertThat(wire.at("/payload/required_minimums_met").booleanValue()).isFalse();
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, false), ChallengeType.PRACTICAL);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getScore()).isEqualByComparingTo("99");
        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).hasSize(1);
    }

    @Test
    void aWaiverLiftsTheMinimumVetoOnlyForItsRevisionAndKeepsTheOriginalConstraint() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), "global-plan-correction", 1, false), ChallengeType.PRACTICAL);
        assertThat(rectifications.apply(UUID.randomUUID(), waived(fact(fixture, 2, "94.90", "90", AUDIT_TWO)),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getRequiredMinimumsMet()).isFalse();
            assertThat(attempt.getExperience()).isPositive();
        });

        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 3, "90", "91", AUDIT_THREE),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.FAILED);
        assertThat(rectifications.apply(UUID.randomUUID(), waived(fact(fixture, 4, "91", "10", AUDIT_FOUR)),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.FAILED);

        var snapshots = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode lifted = mapper.readTree(snapshots.get(0).getPayload());
        assertThat(lifted.path("status").asText()).isEqualTo("APPROVED");
        assertThat(lifted.path("required_minimums_met").booleanValue()).isFalse();
        assertThat(lifted.path("minimums_waived").booleanValue()).isTrue();
        assertThat(lifted.path("target_experience").asInt()).isPositive();
        JsonNode applied = mapper.readTree(snapshots.get(1).getPayload());
        assertThat(applied.path("status").asText()).isEqualTo("DISAPPROVE");
        assertThat(applied.has("minimums_waived")).isFalse();
        assertThat(mapper.readTree(snapshots.get(2).getPayload()).path("minimums_waived").booleanValue()).isTrue();
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::isMinimumsWaived).containsExactly(true, false, true);
    }

    @Test
    void aWaiverOfAnAttemptWithoutMinimumsChangesNothing() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        assertThat(rectify(UUID.randomUUID(), waived(fact(fixture, 2, "40", "80", AUDIT_TWO))))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AcademicResultStatus.PASSED);
        JsonNode rectified = new ObjectMapper().readTree(
                propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId()).getFirst().getPayload());
        assertThat(rectified.has("minimums_waived")).isFalse();
    }

    @Test
    void recoveredMinimumConstraintKeepsTheNumericGradeAndReconcilesOnlyOnce() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        var response = new ObjectMapper().readValue("{\"attempt_id\":\"" + fixture.attemptId()
                + "\",\"status\":\"COMPLETED\",\"quality\":94.90,\"required_minimums_met\":false}",
                PracticalCorrectionResponse.class);
        Mockito.when(practicalCorrections.find(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(response));
        reconcilePractical();
        reconcilePractical();
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getRequiredMinimumsMet()).isFalse();
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("95");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void recoveredGlobalPlanKeepsOriginalCriteriaAcrossReplayAndRectification(boolean minimums) {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        var response = new ObjectMapper().readValue("{\"attempt_id\":\"" + fixture.attemptId()
                + "\",\"correction_id\":\"original-plan\",\"status\":\"COMPLETED\",\"quality\":99,"
                + "\"required_minimums_met\":" + minimums + ",\"grading_plan\":{\"automatic_grade\":82.50,\"items\":["
                + "{\"item_id\":\"tests\",\"weight\":70,\"score\":90},"
                + "{\"item_id\":\"ai\",\"weight\":30,\"score\":65}]}}", PracticalCorrectionResponse.class);
        Mockito.when(practicalCorrections.find(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(response));

        reconcilePractical();
        reconcilePractical();

        var closed = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(closed.getCorrectionId()).isEqualTo("original-plan");
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("83");
            assertThat(result.getStatus()).isEqualTo(minimums ? AcademicResultStatus.PASSED : AcademicResultStatus.FAILED);
            if (!minimums) {
                assertThat(closed.getExperience()).isZero();
                assertThat(closed.getCoins()).isEqualByComparingTo(BigDecimal.ZERO);
            }
        });
        var originalCriteria = criterionScores.findByAttemptIdOrderByCriterionId(fixture.attemptId());
        assertThat(originalCriteria).extracting("criterionId").containsExactly("ai", "tests");
        assertThat(originalCriteria.getFirst().getContribution()).isEqualByComparingTo("19.5");
        assertThat(originalCriteria.getLast().getContribution()).isEqualByComparingTo("63");
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);

        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 2, "82.50", "99", AUDIT_TWO), ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        reconcilePractical();

        assertThat(criterionScores.findByAttemptIdOrderByCriterionId(fixture.attemptId())).isEqualTo(originalCriteria);
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getRequiredMinimumsMet()).isEqualTo(minimums);
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("99");
            assertThat(result.getStatus()).isEqualTo(minimums ? AcademicResultStatus.PASSED : AcademicResultStatus.FAILED);
        });
    }

    @Test
    void recoveredGlobalPlanStoresANotApplicableItemWithoutAScore() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        // A plan whose not applicable item was excluded from the grade travels without a score.
        var response = new ObjectMapper().readValue("{\"attempt_id\":\"" + fixture.attemptId()
                + "\",\"correction_id\":\"original-plan\",\"status\":\"COMPLETED\",\"quality\":85,"
                + "\"required_minimums_met\":true,\"grading_plan\":{\"automatic_grade\":85.00,\"items\":["
                + "{\"item_id\":\"correctness\",\"weight\":50,\"effective_weight\":62.5,"
                + "\"not_applicable\":false,\"minimum\":60,\"score\":100},"
                + "{\"item_id\":\"ai\",\"weight\":30,\"effective_weight\":37.5,"
                + "\"not_applicable\":false,\"score\":60},"
                + "{\"item_id\":\"no_dead_code\",\"weight\":20,\"effective_weight\":0,"
                + "\"not_applicable\":true,\"score\":null}]}}", PracticalCorrectionResponse.class);
        Mockito.when(practicalCorrections.find(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(response));

        reconcilePractical();

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getCorrectionId())
                .isEqualTo("original-plan");
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("85");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        var criteria = criterionScores.findByAttemptIdOrderByCriterionId(fixture.attemptId());
        assertThat(criteria).extracting("criterionId", "notApplicable").containsExactly(
                tuple("ai", false), tuple("correctness", false), tuple("no_dead_code", true));
        assertThat(criteria.getFirst().getContribution()).isEqualByComparingTo("22.5");
        assertThat(criteria.get(1).getContribution()).isEqualByComparingTo("62.5");
        assertThat(criteria.getLast().getScore()).isEqualByComparingTo("0");
        assertThat(criteria.getLast().getContribution()).isEqualByComparingTo("0");
    }

    @Test
    void roundedRedistributionRecoversAndReplaysWithoutDuplicatingTheClosure() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        var response = new ObjectMapper().readValue("{\"attempt_id\":\"" + fixture.attemptId()
                + "\",\"correction_id\":\"rounded-plan\",\"status\":\"COMPLETED\",\"quality\":85,"
                + "\"required_minimums_met\":true,\"grading_plan\":{\"automatic_grade\":85,\"items\":["
                + "{\"item_id\":\"a\",\"weight\":20,\"effective_weight\":33.333333333333,\"score\":100},"
                + "{\"item_id\":\"b\",\"weight\":20,\"effective_weight\":33.333333333333,\"score\":60},"
                + "{\"item_id\":\"c\",\"weight\":20,\"effective_weight\":33.333333333333,\"score\":95},"
                + "{\"item_id\":\"d\",\"weight\":40,\"effective_weight\":0,\"not_applicable\":true,\"score\":null}]}}",
                PracticalCorrectionResponse.class);
        Mockito.when(practicalCorrections.find(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(response));

        reconcilePractical();
        reconcilePractical();

        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow()).satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("85");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        assertThat(criterionScores.findByAttemptIdOrderByCriterionId(fixture.attemptId())).hasSize(4);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
    }

    @Test
    void invalidRecoveredPlanLeavesTheAttemptPendingWithoutPartialWrites() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        var response = new ObjectMapper().readValue("{\"attempt_id\":\"" + fixture.attemptId()
                + "\",\"status\":\"COMPLETED\",\"quality\":90,\"required_minimums_met\":true,"
                + "\"grading_plan\":{\"items\":[{\"item_id\":\"tests\",\"weight\":90,\"score\":90}]}}",
                PracticalCorrectionResponse.class);
        Mockito.when(practicalCorrections.find(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(response));

        reconcilePractical();

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(criterionScores.findByAttemptIdOrderByCriterionId(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    @Test
    void explicitTrueStillUsesTheThresholdAndLegacyRemainsUnconstrained() {
        for (Boolean minimums : new Boolean[] {null, true}) {
            for (String score : List.of("40", "95")) {
                var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
                transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                        new CorrectionFact("COMPLETED", new BigDecimal(score), null, 1, minimums), ChallengeType.PRACTICAL);
                assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getStatus())
                        .isEqualTo("95".equals(score) ? AcademicResultStatus.PASSED : AcademicResultStatus.FAILED);
                assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getRequiredMinimumsMet()).isEqualTo(minimums);
            }
        }
    }

    @Test
    void unsupportedMinimumConstraintsLeaveNoReceiptOrAcademicSideEffect() {
        for (GradingMode mode : List.of(GradingMode.MANUAL, GradingMode.MIXED)) {
            for (AttemptStatus status : List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED, AttemptStatus.FAILED)) {
                var fixture = createAttempt(ChallengeType.PRACTICAL, status);
                setVersionGradingMode(fixture, mode);
                UUID event = UUID.randomUUID();
                assertThatThrownBy(() -> transitions.correctAttempt(event, fixture.attemptId(),
                        new CorrectionFact("COMPLETED", QUALITY, null, 1, false), ChallengeType.PRACTICAL))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThat(receipts.findById(event)).isEmpty();
                assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
            }
        }
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        assertThatThrownBy(() -> transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("NO_COMPILE", null, null, 1, false), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class);
        var theoretical = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        assertThatThrownBy(() -> transitions.correctAttempt(UUID.randomUUID(), theoretical.attemptId(),
                new CorrectionFact("COMPLETED", QUALITY, null, 1, false), ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void expiredAttemptKeepsTheOriginalConstraintWhenALateCorrectionIsReplayed() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.FAILED);
        var attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setClosureReason("EXPIRED");
        attempts.saveAndFlush(attempt);
        var fact = new CorrectionFact("COMPLETED", new BigDecimal("94.90"), null, 1, false);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(), fact, ChallengeType.PRACTICAL);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(), fact, ChallengeType.PRACTICAL);
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getRequiredMinimumsMet()).isFalse();
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThatThrownBy(() -> transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), null, 1, true), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    @Test
    void failedClosureRollsBackTheMinimumFactReceiptResultAndClosureTogether() {
        var fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        UUID event = UUID.randomUUID();
        makeCompletionFail();
        assertThatThrownBy(() -> transitions.correctAttempt(event, fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("94.90"), null, 1, false), ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getRequiredMinimumsMet()).isNull();
        assertThat(receipts.findById(event)).isEmpty();
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    @Test
    void deferredGradeIsAppliedByANewServiceContextOverTheCommittedReceipt() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID gradeEvent = UUID.randomUUID();
        UUID finalizationEvent = UUID.randomUUID();
        correctAttempt(gradeEvent, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        try (AnnotationConfigApplicationContext restarted = freshContext(RestartPersistence.class,
                RestartedServices.class)) {
            restarted.getBean(AttemptFactTransitions.class).applyFinalization(
                    finalizationEvent, fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);
        }

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.COMPLETED);
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
    }

    @Test
    void incomingFactsSliceDoesNotRegisterSchedulersOrKafkaContainers() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        context.getBeansOfType(KafkaListenerEndpointRegistry.class).values().forEach(registry ->
                assertThat(registry.getListenerContainers()).isEmpty());
    }

    @Test
    void finalizationCancelsScheduledAttemptExpirationOutboxEvent() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID timeoutEventId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(timeoutEventId)
                .aggregateType(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_TIMEOUT)
                .aggregateId(fixture.attemptId())
                .eventType(ChallengeEventTypes.ATTEMPT_EXPIRED)
                .payload("{}")
                .status(OutboxEventStatus.PENDING)
                .publishAt(LocalDateTime.now().plusMinutes(20))
                .createdBy(STUDENT_ID)
                .createdAt(LocalDateTime.now())
                .attemptCount(0)
                .build());

        UUID finalizationEvent = UUID.randomUUID();
        transitions.applyFinalization(finalizationEvent, fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);

        OutboxEventEntity timeoutEvent = outbox.findById(timeoutEventId).orElseThrow();
        assertThat(timeoutEvent.getStatus()).isEqualTo(OutboxEventStatus.CANCELLED);
        assertThat(timeoutEvent.getDeletedAt()).isNotNull();
    }

    @Test
    void finalizationAfterExpiresAtMarksAttemptAsLate() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.ofInstant(SUBMITTED_AT.minusSeconds(10), ZoneId.systemDefault()));
        attempts.saveAndFlush(attempt);

        UUID finalizationEvent = UUID.randomUUID();
        transitions.applyFinalization(finalizationEvent, fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);

        AttemptEntity updated = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(updated.getIsLate()).isTrue();
    }

    @Test
    void finalizationBeforeExpiresAtKeepsAttemptNotLate() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.ofInstant(SUBMITTED_AT.plusSeconds(600), ZoneId.systemDefault()));
        attempts.saveAndFlush(attempt);

        UUID finalizationEvent = UUID.randomUUID();
        transitions.applyFinalization(finalizationEvent, fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);

        AttemptEntity updated = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(updated.getIsLate()).isFalse();
    }

    /**
     * Verifies that when a practical attempt is finalized on time before its expiresAt deadline,
     * the scheduled expiration outbox alarm is cancelled (status CANCELLED and deletedAt populated)
     * and the attempt transitions to SUBMITTED with isLate remaining false.
     */
    @Test
    void finalizationOnTimeCancelsScheduledAttemptExpirationOutboxEventAndLeavesAttemptNotLate() {
        // Arrange: create an active practical attempt expiring in the future
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.ofInstant(SUBMITTED_AT.plusSeconds(600), ZoneId.systemDefault()));
        attempts.saveAndFlush(attempt);

        // Schedule an outbox timeout alarm for the attempt
        UUID timeoutEventId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(timeoutEventId)
                .aggregateType(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_TIMEOUT)
                .aggregateId(fixture.attemptId())
                .eventType(ChallengeEventTypes.ATTEMPT_EXPIRED)
                .payload("{}")
                .status(OutboxEventStatus.PENDING)
                .publishAt(LocalDateTime.ofInstant(SUBMITTED_AT.plusSeconds(600), ZoneId.systemDefault()))
                .createdBy(STUDENT_ID)
                .createdAt(LocalDateTime.now())
                .attemptCount(0)
                .build());

        // Act: apply on-time finalization fact
        UUID finalizationEvent = UUID.randomUUID();
        transitions.applyFinalization(finalizationEvent, fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);

        // Assert: attempt is SUBMITTED and not late
        AttemptEntity updated = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(updated.getIsLate()).isFalse();

        // Assert: the scheduled timeout alarm in outbox was cancelled
        OutboxEventEntity timeoutEvent = outbox.findById(timeoutEventId).orElseThrow();
        assertThat(timeoutEvent.getStatus()).isEqualTo(OutboxEventStatus.CANCELLED);
        assertThat(timeoutEvent.getDeletedAt()).isNotNull();
    }

    @Test
    void finalizationWithAlreadyClaimedAlarmStillSubmitsLateWithoutCancelling() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.ofInstant(SUBMITTED_AT.minusSeconds(10), ZoneId.systemDefault()));
        attempts.saveAndFlush(attempt);
        UUID timeoutEventId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(timeoutEventId)
                .aggregateType(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_TIMEOUT)
                .aggregateId(fixture.attemptId())
                .eventType(ChallengeEventTypes.ATTEMPT_EXPIRED)
                .payload("{}")
                .status(OutboxEventStatus.PUBLISHING)
                .publishingStartedAt(LocalDateTime.now())
                .publishAt(LocalDateTime.now().minusMinutes(1))
                .createdBy(STUDENT_ID)
                .createdAt(LocalDateTime.now().minusMinutes(30))
                .attemptCount(0)
                .build());

        UUID finalizationEvent = UUID.randomUUID();
        transitions.applyFinalization(finalizationEvent, fixture.attemptId(), SUBMITTED_AT, ChallengeType.PRACTICAL);

        AttemptEntity updated = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(updated.getIsLate()).isTrue();
        OutboxEventEntity timeoutEvent = outbox.findById(timeoutEventId).orElseThrow();
        assertThat(timeoutEvent.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHING);
    }

    /** Verifies end-to-end against real PostgreSQL that when Gateway HTTP communication fails
     * during a practical ATTEMPT_FINALIZED event, the attempt remains in STARTED status without
     * recording a receipt or dispatching transition events, and is subsequently reconciled to
     * SUBMITTED status by PracticalAttemptRecovery once Gateway connectivity recovers.
     */
    @Test
    @DisplayName("Practical finalization defers on Gateway failure and reconciles to SUBMITTED upon Gateway recovery")
    void practicalFinalizationDefersWhenGatewayFailsAndReconcilesWhenGatewayRecovers() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID eventId = UUID.randomUUID();
        ChallengeEventListener listener = new ChallengeEventListener(
                new ChallengeEventEnvelopes(new ObjectMapper(), ChallengeEventProducers.of(
                        List.of(ChallengeEventEnvelopes.DEFAULT_PRACTICAL.split(",")),
                        List.of(ChallengeEventEnvelopes.DEFAULT_THEORETICAL.split(","))),
                        Mockito.mock(EventOrganizationGuard.class)),
                contentConfirmation, Mockito.mock(ChallengeLifecycle.class), transitions, practicalFacts,
                theoreticalFacts, new SimpleMeterRegistry());

        Mockito.when(practicalFinalization.submittedAt(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new RestClientException("503 Service Unavailable"));

        listener.onMessage("{\"event_id\":\"" + eventId + "\",\"event_type\":\"ATTEMPT_FINALIZED\","
                + "\"event_version\":1,\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION + "\","
                + "\"producer\":\"practical-challenge-service\","
                + "\"payload\":{\"attempt_id\":\"" + fixture.attemptId() + "\"}}");

        AttemptEntity started = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getSubmittedAt()).isNull();
        assertThat(receipts.findById(eventId)).isEmpty();

        Mockito.when(practicalFinalization.findSubmission(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(SUBMITTED_AT));

        reconcilePractical();

        AttemptEntity finalized = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(finalized.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(finalized.getSubmittedAt())
                .isEqualTo(LocalDateTime.ofInstant(SUBMITTED_AT, ZoneId.systemDefault()));
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(1);
    }

    @Test
    void rectifyingAnEarlierFailureCannotAwardAgainAfterALaterApproval() {
        AttemptFixture first = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), first, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        AttemptFixture second = nextAttempt(first);
        correctAttempt(UUID.randomUUID(), second, "COMPLETED", new BigDecimal("80"), ChallengeType.THEORETICAL);
        AttemptEntity rewarded = attempts.findById(second.attemptId()).orElseThrow();
        String originalClosure = businessEvents(outbox.findByAggregateId(first.attemptId())).getFirst().getPayload();

        var preview = reevaluationPreview.previewTheoretical(first.attemptId(),
                new BigDecimal("40"), new BigDecimal("90"));
        assertThat(preview.proposedVerdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(preview.proposedCoins()).isZero();
        assertThat(preview.proposedExperience()).isZero();
        assertThat(attempts.findById(first.attemptId()).orElseThrow().isRewardsSuppressed()).isFalse();

        assertThat(rectify(UUID.randomUUID(), fact(first, 2, "40", "90", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(rectify(UUID.randomUUID(), fact(first, 3, "90", "95", AUDIT_THREE)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        AttemptEntity suppressed = attempts.findById(first.attemptId()).orElseThrow();
        assertThat(suppressed.isRewardsSuppressed()).isTrue();
        assertThat(suppressed.getCoins()).isZero();
        assertThat(suppressed.getExperience()).isZero();
        assertThat(results.findByAttemptId(first.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            assertThat(result.getScore()).isEqualByComparingTo("95");
        });
        assertThat(businessEvents(outbox.findByAggregateId(first.attemptId()))).hasSize(3)
                .filteredOn(event -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(event.getAggregateType()))
                .singleElement().satisfies(event -> assertThat(event.getPayload()).isEqualTo(originalClosure));
        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(first.attemptId())).hasSize(2)
                .allSatisfy(revision -> {
                    JsonNode payload = new ObjectMapper().readTree(revision.getPayload());
                    assertThat(payload.path("target_experience").asInt()).isZero();
                    assertThat(payload.path("target_coins").decimalValue()).isZero();
                });
        assertThat(attempts.findById(second.attemptId())).hasValueSatisfying(unchanged -> {
            assertThat(unchanged.getCoins()).isEqualByComparingTo(rewarded.getCoins());
            assertThat(unchanged.getExperience()).isEqualTo(rewarded.getExperience());
        });

        // A later revision of the rewarded approval still reproduces its original baseline.
        assertThat(rectify(UUID.randomUUID(), fact(second, 2, "80", "85", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(attempts.findById(second.attemptId())).hasValueSatisfying(revised -> {
            assertThat(revised.isRewardsSuppressed()).isFalse();
            assertThat(revised.getCoins()).isEqualByComparingTo(rewarded.getCoins());
            assertThat(revised.getExperience()).isGreaterThan(rewarded.getExperience());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aRectificationAndConcurrentClosureCannotBothReceiveRewards(boolean rectificationFirst) throws Exception {
        AttemptFixture first = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), first, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        AttemptFixture second = nextAttempt(first);
        UUID leadingId = rectificationFirst ? first.attemptId() : second.attemptId();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch followerEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            AttemptEntity attempt = invocation.getArgument(0);
            if (!leadingId.equals(attempt.getId())) {
                followerEntered.countDown();
            }
            invocation.callRealMethod();
            if (leadingId.equals(attempt.getId())) {
                locked.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out holding reward eligibility");
                }
            }
            return null;
        }).when(rewardEligibility).suppressRepeatRewards(ArgumentMatchers.any());
        Runnable rectifyFirst = () -> assertThat(rectify(UUID.randomUUID(),
                fact(first, 2, "40", "90", AUDIT_TWO))).isEqualTo(AttemptGradeRectification.APPLIED);
        Runnable closeSecond = () -> correctAttempt(UUID.randomUUID(), second,
                "COMPLETED", new BigDecimal("90"), ChallengeType.THEORETICAL);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var leader = executor.submit(rectificationFirst ? rectifyFirst : closeSecond);
            try {
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
                var follower = executor.submit(rectificationFirst ? closeSecond : rectifyFirst);
                assertThat(followerEntered.await(10, TimeUnit.SECONDS)).isTrue();
                release.countDown();
                leader.get(20, TimeUnit.SECONDS);
                follower.get(20, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }

        List<AttemptEntity> stored = attempts.findAllById(List.of(first.attemptId(), second.attemptId()));
        assertThat(stored).filteredOn(attempt -> !attempt.isRewardsSuppressed()).singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.getCoins()).isPositive();
                    assertThat(attempt.getExperience()).isPositive();
                });
        assertThat(stored).filteredOn(AttemptEntity::isRewardsSuppressed).singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.getCoins()).isZero();
                    assertThat(attempt.getExperience()).isZero();
                });
        assertThat(results.findByAttemptId(first.attemptId())).hasValueSatisfying(
                result -> assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED));
        assertThat(results.findByAttemptId(second.attemptId())).hasValueSatisfying(
                result -> assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED));
        assertThat(businessEvents(outbox.findByAggregateId(first.attemptId()))).hasSize(2)
                .filteredOn(event -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(event.getAggregateType()))
                .hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(first.attemptId())))
                .filteredOn(event -> "CHALLENGE_RESULT_RECTIFIED".equals(event.getEventType())).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(second.attemptId()))).hasSize(1);
    }

    private AttemptFixture nextAttempt(AttemptFixture first) {
        AttemptEntity original = attempts.findById(first.attemptId()).orElseThrow();
        UUID id = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().id(id).organizationId(original.getOrganizationId())
                .studentId(original.getStudentId()).challengeId(first.challengeId())
                .challengeVersionId(original.getChallengeVersionId()).courseId(original.getCourseId())
                .status(AttemptStatus.SUBMITTED).attemptNumber(original.getAttemptNumber() + 1)
                .rewardParametersSnapshot(original.getRewardParametersSnapshot())
                .effectiveRetries(original.getEffectiveRetries()).startedAt(original.getStartedAt())
                .submittedAt(original.getSubmittedAt()).createdBy(STUDENT_ID)
                .createdAt(original.getCreatedAt()).build());
        return new AttemptFixture(id, first.challengeId());
    }

    @Test
    void theoreticalRectificationsRecalculateTheSameAttemptWithoutAnotherClosure() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        AttemptEntity original = attempts.findById(fixture.attemptId()).orElseThrow();

        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        AttemptEntity raised = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            assertThat(result.getScore()).isEqualByComparingTo("80");
        });
        assertThat(raised.getCoins()).isGreaterThan(original.getCoins());
        assertThat(raised.getExperience()).isGreaterThan(original.getExperience());
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, fixture.challengeId(), COURSE_ID))
                .hasValueSatisfying(p -> assertThat(p.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED));

        // 60 -> 80 -> 60 style: returning to the first grade is a new revision, not a duplicate.
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 3, "80", "40", UUID.randomUUID().toString())))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        AttemptEntity lowered = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
            assertThat(result.getScore()).isEqualByComparingTo("40");
        });
        assertThat(lowered.getCoins()).isEqualByComparingTo(original.getCoins());
        assertThat(lowered.getExperience()).isEqualTo(original.getExperience());
        assertThat(lowered.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(lowered.getCompletedAt()).isEqualTo(original.getCompletedAt());
        assertThat(lowered.getAttemptNumber()).isEqualTo(original.getAttemptNumber());
        assertThat(lowered.getLifeHoldId()).isEqualTo(original.getLifeHoldId());
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, fixture.challengeId(), COURSE_ID))
                .hasValueSatisfying(p -> assertThat(p.getStatus()).isNotEqualTo(ChallengeProgressStatus.COMPLETED));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::getApplicationStatus, AttemptGradeRevisionEntity::getProposedScore)
                .containsExactly(tuple(AttemptGradeRectification.APPLIED, new BigDecimal("80.00")),
                        tuple(AttemptGradeRectification.APPLIED, new BigDecimal("40.00")));
        UUID closureEventId = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(fixture.attemptId(),
                ChallengeEventTypes.CHALLENGE_COMPLETED).orElseThrow().getId();
        List<AttemptResultPropagationEntity> held = propagations.findByAttemptIdOrderByResultRevisionAsc(
                fixture.attemptId());
        assertThat(held)
                .extracting(AttemptResultPropagationEntity::getResultRevision, AttemptResultPropagationEntity::getStatus,
                        AttemptResultPropagationEntity::getClosureEventId, AttemptResultPropagationEntity::getEventType)
                .containsExactly(
                        tuple(2, AttemptResultPropagationEntity.RELEASED, closureEventId,
                                ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED),
                        tuple(3, AttemptResultPropagationEntity.RELEASED, closureEventId,
                                ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED));
        JsonNode lastPayload = new ObjectMapper().readTree(held.getLast().getPayload());
        assertThat(lastPayload.path("result_revision").asInt()).isEqualTo(3);
        assertThat(lastPayload.path("previous_result_revision").asInt()).isEqualTo(2);
        assertThat(lastPayload.path("status").asText()).isEqualTo("DISAPPROVE");
        assertThat(lastPayload.path("previous_status").asText()).isEqualTo("APPROVED");
        assertThat(lastPayload.path("score").isInt()).isTrue();
        assertThat(lastPayload.path("score").asInt()).isEqualTo(40);
        assertThat(lastPayload.path("previous_score").asInt()).isEqualTo(80);
        assertThat(lastPayload.path("target_experience").asInt()).isEqualTo(original.getExperience());
        assertThat(lastPayload.path("closure_event_id").asText()).isEqualTo(closureEventId.toString());
    }

    @Test
    void rectificationQueuedBeforeTheFirstGradeIsAppliedWhenTheGradeArrives() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.PENDING);

        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);

        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("80"));
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::getApplicationStatus)
                .containsExactly(AttemptGradeRectification.APPLIED);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
    }

    @Test
    void practicalAutomaticRectificationRecalculatesFromTheReceiptQuality() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.PRACTICAL);

        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);

        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("80");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::getSource)
                .containsExactly(ChallengeType.PRACTICAL.name());
    }

    @Test
    void practicalCompilationFailureIsRectifiedFromAZeroBaseline() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "NO_COMPILE", null, ChallengeType.PRACTICAL);

        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 2, "0", "70", AUDIT_TWO),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);

        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("70"));
    }

    @Test
    void practicalRectificationOfANonAutomaticGradeIsAConflict() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.PRACTICAL);
        // The version turns MANUAL after closing so the guard, not the lifecycle, refuses the revision.
        setVersionGradingMode(fixture, GradingMode.MANUAL);

        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::getConflictReason).containsExactly("manual-grade");

        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("40"));
    }

    @Test
    void rectifiedResultIsPublishedInTheGradeTransactionAndAdjustedIdempotently() throws Exception {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        UUID closureId = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(fixture.attemptId(),
                ChallengeEventTypes.CHALLENGE_COMPLETED).orElseThrow().getId();

        // Publication is already durable before Accounting confirms the closure.

        confirmations.save(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closureId,
                fixture.attemptId(), SUBMITTED_AT.minusSeconds(60)));


        AttemptResultPropagationEntity released = propagations.findByAttemptIdOrderByResultRevisionAsc(
                fixture.attemptId()).getFirst();
        UUID firstEventId = released.getEventId();
        assertThat(released.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        OutboxEventEntity row = outbox.findById(firstEventId).orElseThrow();
        assertThat(row.getAggregateType()).isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_RECTIFICATION);
        assertThat(row.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        JsonNode envelope = new ObjectMapper().readTree(row.getPayload());
        assertThat(envelope.path("event_id").asText()).isEqualTo(firstEventId.toString());
        assertThat(envelope.path("event_type").asText()).isEqualTo(ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED);
        assertThat(envelope.path("payload").path("result_revision").asInt()).isEqualTo(2);
        assertThat(envelope.path("payload").path("score").asInt()).isEqualTo(80);

        UUID answer = UUID.randomUUID();
        publication.recordAdjusted(answer, firstEventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                new AccountingAdjustmentAmounts(new BigDecimal("40"),
                new BigDecimal("40"), -1));
        publication.recordAdjusted(answer, firstEventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, 2,
                new AccountingAdjustmentAmounts(new BigDecimal("40"),
                new BigDecimal("40"), -1));
        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).singleElement()
                .satisfies(adjusted -> {
                    assertThat(adjusted.getStatus()).isEqualTo(AttemptResultPropagationEntity.ADJUSTED);
                    assertThat(adjusted.getOutcomeEventId()).isEqualTo(answer);
                    assertThat(adjusted.getCoinsTotal()).isEqualByComparingTo("40");
                    assertThat(adjusted.getLifeDelta()).isEqualTo(-1);
                });

    }

    @Test
    void rectifiedResultRejectedForAnotherReasonIsNotPublishedAgain() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO));
        UUID closureId = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(fixture.attemptId(),
                ChallengeEventTypes.CHALLENGE_COMPLETED).orElseThrow().getId();
        confirmations.save(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closureId,
                fixture.attemptId(), SUBMITTED_AT.minusSeconds(60)));

        UUID eventId = propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId()).getFirst()
                .getEventId();

        publication.recordRejected(UUID.randomUUID(), eventId, fixture.attemptId(), STUDENT_ID, COURSE_ID, null,
                "ADJUSTMENT_BLOCKED_BY_PENDING_HOLDS");
        confirmations.save(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closureId,
                fixture.attemptId(), SUBMITTED_AT.plusSeconds(60)));


        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).singleElement()
                .satisfies(rejected -> {
                    assertThat(rejected.getStatus()).isEqualTo(AttemptResultPropagationEntity.REJECTED);
                    assertThat(rejected.getOutcomeReason()).isEqualTo("ADJUSTMENT_BLOCKED_BY_PENDING_HOLDS");
                });
    }

    @Test
    void rectificationFromAnotherAuthorityIsRejected() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.PRACTICAL);

        assertThatThrownBy(() -> rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId())).isEmpty();
    }

    @Test
    void outOfOrderDuplicatedAndReusedRectificationsConvergeOnTheHighestRevision() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        UUID revisionTwoEvent = UUID.randomUUID();

        assertThat(rectify(UUID.randomUUID(), fact(fixture, 3, "80", "65.5", UUID.randomUUID().toString())))
                .isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("40"));

        assertThat(rectify(revisionTwoEvent, fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("66"));

        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80.00", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(rectify(revisionTwoEvent, fact(fixture, 2, "40", "90", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        // Redelivering the same contradiction keeps a single row of evidence.
        assertThat(rectify(revisionTwoEvent, fact(fixture, 2, "40", "90", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "90", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 4, "65.5", "90", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(revisionConflicts.findAll())
                .filteredOn(conflict -> conflict.getAttemptId().equals(fixture.attemptId()))
                .extracting(AttemptGradeRevisionConflictEntity::getReason)
                .containsExactlyInAnyOrder("event-id-reused", "revision-reused", "audit-id-reused");
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::getApplicationStatus)
                .containsExactly(AttemptGradeRectification.APPLIED, AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("66"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
    }

    @Test
    void alteredAuditFieldsOfAStoredRevisionAreConflicts() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        UUID eventId = UUID.randomUUID();
        assertThat(rectify(eventId, fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        GradeRectificationFact original = fact(fixture, 2, "40", "80", AUDIT_TWO);
        List<GradeRectificationFact> altered = List.of(
                new GradeRectificationFact(fixture.attemptId(), 2, new BigDecimal("41"), original.quality(),
                        AUDIT_TWO, original.reason(), original.performedByUserId(), original.rectifiedAt(), false,
                        original.criteria(), original.requiredMinimumsMet(), original.criteriaValidationError()),
                new GradeRectificationFact(fixture.attemptId(), 2, original.previousQuality(), original.quality(),
                        AUDIT_TWO, "Otro motivo", original.performedByUserId(), original.rectifiedAt(), false,
                        original.criteria(), original.requiredMinimumsMet(), original.criteriaValidationError()),
                new GradeRectificationFact(fixture.attemptId(), 2, original.previousQuality(), original.quality(),
                        AUDIT_TWO, original.reason(), "99", original.rectifiedAt(), false,
                        original.criteria(), original.requiredMinimumsMet(), original.criteriaValidationError()),
                new GradeRectificationFact(fixture.attemptId(), 2, original.previousQuality(), original.quality(),
                        AUDIT_TWO, original.reason(), original.performedByUserId(),
                        original.rectifiedAt().plusSeconds(1), false,
                        original.criteria(), original.requiredMinimumsMet(), original.criteriaValidationError()),
                new GradeRectificationFact(fixture.attemptId(), 2, original.previousQuality(), original.quality(),
                        AUDIT_TWO, original.reason(), original.performedByUserId(), original.rectifiedAt(), true,
                        original.criteria(), original.requiredMinimumsMet(), original.criteriaValidationError()));

        for (GradeRectificationFact fact : altered) {
            assertThat(rectify(UUID.randomUUID(), fact)).isEqualTo(AttemptGradeRectification.CONFLICT);
            assertThat(rectify(eventId, fact)).isEqualTo(AttemptGradeRectification.CONFLICT);
        }
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80.00", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                .extracting(AttemptGradeRevisionEntity::getApplicationStatus)
                .containsExactly(AttemptGradeRectification.APPLIED);
    }

    @Test
    void rectificationsWithoutAnEligibleBaselineDoNotChangeTheAttempt() {
        AttemptFixture graded = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), graded, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        assertThat(rectify(UUID.randomUUID(), fact(graded, 2, "50", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(results.findByAttemptId(graded.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("40"));

        AttemptFixture open = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.STARTED);
        assertThat(rectify(UUID.randomUUID(), fact(open, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.PENDING);

        AttemptFixture expired = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.FAILED);
        assertThat(rectify(UUID.randomUUID(), fact(expired, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(attempts.findById(expired.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(results.findByAttemptId(expired.attemptId())).isEmpty();

        AttemptFixture practical = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.COMPLETED);
        assertThatThrownBy(() -> rectify(UUID.randomUUID(), fact(practical, 2, "40", "80", AUDIT_TWO)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rectify(UUID.randomUUID(), fact(graded, 1, "40", "80", AUDIT_TWO)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rectify(UUID.randomUUID(), fact(graded, 2, "40", "80.123", AUDIT_TWO)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rectifiedSnapshotDoesNotCloseTheAttemptAndTheEventsApplyWhenTheyArrive() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        Mockito.when(theoretical.findCorrection(Mockito.any(), Mockito.any()))
                .thenReturn(Optional.of(snapshot(fixture, 2, "80")));

        reconcileTheoretical();

        assertThat(attempts.findById(fixture.attemptId())).hasValueSatisfying(attempt ->
                assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED));
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();

        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);

        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            assertThat(result.getScore()).isEqualByComparingTo("80");
        });
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .filteredOn(row -> AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT.equals(row.getAggregateType())).hasSize(1);
    }

    @Test
    void lateSubmissionPenaltyIsAppliedOnceToTheRectifiedGrade() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.STARTED);
        setVersionDueDate(fixture, SUBMITTED_AT.minusSeconds(1));
        setVersionLatePolicy(fixture, LatePolicy.ACCEPT_WITH_PENALTY, 20);
        applyFinalization(UUID.randomUUID(), fixture, SUBMITTED_AT, ChallengeType.THEORETICAL);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("50"), ChallengeType.THEORETICAL);
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("40"));

        assertThat(rectify(UUID.randomUUID(), fact(fixture, 2, "50", "100", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);

        // 100 less 20 %, not 100 less 20 % twice and not 80 less 20 %.
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("80"));
    }

    @Test
    void rectifyingOneOfTwoAttemptsChangesTheProgressOnlyWhenTheAggregateChanges() {
        AttemptFixture first = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        AttemptEntity firstAttempt = attempts.findById(first.attemptId()).orElseThrow();
        ChallengeVersionEntity version = versions.findById(firstAttempt.getChallengeVersionId()).orElseThrow();
        version.setRetries(2);
        versions.saveAndFlush(version);
        UUID secondId = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().id(secondId).organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(STUDENT_ID)
                .challengeId(first.challengeId()).challengeVersionId(version.getId()).courseId(COURSE_ID)
                .status(AttemptStatus.SUBMITTED).attemptNumber(2)
                .rewardParametersSnapshot(firstAttempt.getRewardParametersSnapshot())
                .effectiveRetries(firstAttempt.getEffectiveRetries())
                .startedAt(firstAttempt.getStartedAt()).submittedAt(firstAttempt.getSubmittedAt())
                .createdBy(STUDENT_ID).createdAt(firstAttempt.getCreatedAt()).build());
        AttemptFixture second = new AttemptFixture(secondId, first.challengeId());
        correctAttempt(UUID.randomUUID(), first, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        correctAttempt(UUID.randomUUID(), second, "COMPLETED", new BigDecimal("80"), ChallengeType.THEORETICAL);
        assertThat(progressOf(first)).isEqualTo(ChallengeProgressStatus.COMPLETED);

        // The approved second attempt still decides the aggregate.
        AttemptEntity secondBefore = attempts.findById(secondId).orElseThrow();
        rectify(UUID.randomUUID(), fact(first, 2, "40", "50", AUDIT_TWO));
        assertThat(progressOf(first)).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(attempts.findById(secondId)).hasValueSatisfying(untouched -> {
            assertThat(untouched.getCoins()).isEqualByComparingTo(secondBefore.getCoins());
            assertThat(untouched.getExperience()).isEqualTo(secondBefore.getExperience());
        });
        assertThat(results.findByAttemptId(secondId))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("80"));

        // Removing the only approval changes it.
        rectify(UUID.randomUUID(), fact(second, 2, "80", "30", AUDIT_TWO));
        assertThat(progressOf(first)).isNotEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    void aFailureWhileApplyingLeavesNothingAndTheRedeliveryApplies() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", new BigDecimal("40"), ChallengeType.THEORETICAL);
        AttemptEntity original = attempts.findById(fixture.attemptId()).orElseThrow();
        UUID eventId = UUID.randomUUID();
        doThrow(new IllegalStateException("crash before commit")).when(
                (AttemptResultPropagationRecorder) AopTestUtils.getUltimateTargetObject(propagationRecorder))
                .record(ArgumentMatchers.any(), ArgumentMatchers.any());

        assertThatThrownBy(() -> rectify(eventId, fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .hasMessageContaining("crash before commit");
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId())).isEmpty();
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getScore()).isEqualByComparingTo("40"));
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getCoins())
                .isEqualByComparingTo(original.getCoins());

        Mockito.reset(propagationRecorder);
        assertThat(rectify(eventId, fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(rectify(eventId, fact(fixture, 2, "40", "80", AUDIT_TWO)))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).hasSize(1);
    }

    private ChallengeProgressStatus progressOf(AttemptFixture fixture) {
        return projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, fixture.challengeId(), COURSE_ID)
                .orElseThrow().getStatus();
    }

    private static TheoreticalCorrectionResponse snapshot(AttemptFixture fixture, int revision, String quality) {
        return new TheoreticalCorrectionResponse(fixture.attemptId(), "COMPLETED", new BigDecimal(quality), revision);
    }

    private String rectify(UUID eventId, GradeRectificationFact fact) {
        return rectifications.apply(eventId, fact, ChallengeType.THEORETICAL);
    }

    private static GradeRectificationFact waived(GradeRectificationFact fact) {
        return new GradeRectificationFact(fact.attemptId(), fact.gradeRevision(), fact.previousQuality(), fact.quality(),
                fact.auditId(), fact.reason(), fact.performedByUserId(), fact.rectifiedAt(), true,
                fact.criteria(), fact.requiredMinimumsMet(), fact.criteriaValidationError());
    }

    private static GradeRectificationFact fact(AttemptFixture fixture, int revision, String previous, String quality,
            String auditId) {
        return new GradeRectificationFact(fixture.attemptId(), revision, new BigDecimal(previous),
                new BigDecimal(quality), auditId, "Se contemplo el punto 3", "42", SUBMITTED_AT, false,
                null, null, null);
    }

    @Test
    void practicalCriteriaRectificationOverridesMinimumsSplitsXpAndInterleavesWithGlobal() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("70.00"), null, 1, Boolean.FALSE),
                ChallengeType.PRACTICAL);

        assertThat(results.findByAttemptId(fixture.attemptId()))
                .hasValueSatisfying(result -> assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED));

        List<RectifiedCriterion> rev2Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Design",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("75.00"),
                        new BigDecimal("45.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("50.00"),
                        new BigDecimal("20.00"), new BigDecimal("50"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        // Source claims 70.00 (mismatch with Motor's 65.00) and required_minimums_met=false (mismatch with true).
        double mismatchesBefore = mismatchCount();
        UUID rev2Event = UUID.randomUUID();
        GradeRectificationFact rev2Fact = new GradeRectificationFact(
                fixture.attemptId(), 2, new BigDecimal("70.00"), new BigDecimal("70.00"),
                AUDIT_TWO, "Criteria review", "42", SUBMITTED_AT, false,
                rev2Criteria, Boolean.FALSE, null);

        assertThat(rectifications.apply(rev2Event, rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(mismatchCount()).isEqualTo(mismatchesBefore + 1.0d);

        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("65");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        assertThat(attempts.findById(fixture.attemptId())).hasValueSatisfying(attempt -> {
            assertThat(attempt.getRequiredMinimumsMet()).isFalse();
            assertThat(attempt.getExperience()).isPositive();
        });
        assertThat(experienceRows.findByAttemptIdOrderByPosition(fixture.attemptId()))
                .extracting(AttemptExperienceRowEntity::getRowId)
                .containsExactly("criterion-c1", "criterion-c2");

        // Replay of rev2 with source quality 70.00 is duplicate and does not re-increment mismatch metric.
        assertThat(rectifications.apply(rev2Event, rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(mismatchCount()).isEqualTo(mismatchesBefore + 1.0d);

        // Global adjustment (rev3) after criteria revision (rev2), using source's rev2 quality 70.00.
        assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 3, "70.00", "80.00", AUDIT_THREE),
                ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);
        // Rev3 inherits rev2's minimums override (true) and criterion shares (45:20).
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("80");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        List<AttemptExperienceRowEntity> rev3XpRows = experienceRows.findByAttemptIdOrderByPosition(fixture.attemptId());
        assertThat(rev3XpRows).extracting(AttemptExperienceRowEntity::getRowId)
                .containsExactly("criterion-c1", "criterion-c2");
        assertThat(rev3XpRows.get(0).getXpAwarded()).isEqualByComparingTo("55.38");
        assertThat(rev3XpRows.get(1).getXpAwarded()).isEqualByComparingTo("24.62");

        // Another dimension revision (rev4) after global adjustment (rev3), passing with a capped 0-contribution row.
        List<RectifiedCriterion> rev4Dimensions = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "CORRECTNESS", "Correctness",
                        new BigDecimal("80"), new BigDecimal("80"), new BigDecimal("80.00"),
                        new BigDecimal("64.00"), null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "STYLE", "Style",
                        new BigDecimal("20"), new BigDecimal("20"), new BigDecimal("100.00"),
                        new BigDecimal("0.00"), null, null, false, Boolean.TRUE, CriterionSource.DETERMINISTIC));
        GradeRectificationFact rev4Fact = new GradeRectificationFact(
                fixture.attemptId(), 4, new BigDecimal("80.00"), new BigDecimal("64.00"),
                AUDIT_FOUR, "Dimension cap", "42", SUBMITTED_AT, true,
                rev4Dimensions, null, null);
        assertThat(rectifications.apply(UUID.randomUUID(), rev4Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("64"));

        // Verify committed state in a fresh transaction/persistence context and ensure no duplicate propagation on replay.
        UUID rev4ReplayEvent = UUID.randomUUID();
        GradeRectificationFact rev4Replay = new GradeRectificationFact(
                fixture.attemptId(), 4, new BigDecimal("80.00"), new BigDecimal("64.00"),
                AUDIT_FOUR, "Dimension cap", "42", SUBMITTED_AT, true,
                rev4Dimensions, null, null);
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            List<AttemptGradeRevisionEntity> all =
                    gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId());
            assertThat(all).hasSize(3);
            assertThat(all.get(0).isSourceMismatch()).isTrue();
            assertThat(all.get(0).getSourceQuality()).isEqualByComparingTo("70.00");
            assertThat(all.get(0).getQuality()).isEqualByComparingTo("65.00");
            assertThat(all.get(0).getSourceMinimumsMet()).isFalse();
            assertThat(all.get(0).getRequiredMinimumsMet()).isTrue();
            assertThat(all.get(0).getCriteria()).hasSize(2);
            assertThat(experienceRows.findByAttemptIdOrderByPosition(fixture.attemptId()))
                    .extracting(AttemptExperienceRowEntity::getRowId)
                    .containsExactly("dimension-CORRECTNESS", "dimension-STYLE");
            assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).hasSize(3);
        });
        assertThat(rectifications.apply(rev4ReplayEvent, rev4Replay, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).hasSize(3);
    }

    @Test
    void pendingCriteriaRevisionReloadedFromPostgresAppliesInChainWithNumericXpAndImmutableOriginal() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("50.00"), null, 1, Boolean.FALSE,
                        List.of(new CriterionScore("c1", "Design", new BigDecimal("100"),
                                new BigDecimal("50.00"), null, CriterionSource.NON_DETERMINISTIC,
                                new BigDecimal("100"), false, new BigDecimal("60"), Boolean.FALSE,
                                null, null, null))),
                ChallengeType.PRACTICAL);

        List<RectifiedCriterion> rev3Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Design",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("90.00"),
                        new BigDecimal("45.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("70.00"),
                        new BigDecimal("35.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        UUID rev3Event = UUID.randomUUID();
        GradeRectificationFact rev3Fact = new GradeRectificationFact(
                fixture.attemptId(), 3, new BigDecimal("70.00"), new BigDecimal("80.00"),
                AUDIT_THREE, "Rev 3 pending", "42", SUBMITTED_AT, false,
                rev3Criteria, Boolean.TRUE, null);

        // Transaction 2: persist rev3 as PENDING and commit.
        txTemplate.executeWithoutResult(status ->
                assertThat(rectifications.apply(rev3Event, rev3Fact, ChallengeType.PRACTICAL))
                        .isEqualTo(AttemptGradeRectification.PENDING));

        List<RectifiedCriterion> rev2Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Design",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("60.00"),
                        new BigDecimal("30.00"), new BigDecimal("70"), Boolean.FALSE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("80.00"),
                        new BigDecimal("40.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact rev2Fact = new GradeRectificationFact(
                fixture.attemptId(), 2, new BigDecimal("50.00"), new BigDecimal("70.00"),
                AUDIT_TWO, "Rev 2 arrives", "42", SUBMITTED_AT, false,
                rev2Criteria, Boolean.FALSE, null);

        // Transaction 3: apply rev2 in a new context, triggering reloaded rev3 continuation from DB.
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            assertThat(rectifications.apply(UUID.randomUUID(), rev2Fact, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.APPLIED);
        });

        // Transaction 4: verify committed state, numeric XP, immutable original criteria, and 1 propagation per apply.
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(fixture.attemptId()))
                    .extracting(AttemptGradeRevisionEntity::getApplicationStatus)
                    .containsExactly(AttemptGradeRectification.APPLIED, AttemptGradeRectification.APPLIED);
            assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
                assertThat(result.getScore()).isEqualByComparingTo("80");
                assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            });
            // Medium difficulty max XP = 100 in fixture -> 80% = 80 XP split 45/35.
            int totalXp = attempts.findById(fixture.attemptId()).orElseThrow().getExperience();
            assertThat(totalXp).isEqualTo(80);
            assertThat(experienceRows.findByAttemptIdOrderByPosition(fixture.attemptId()))
                    .extracting(AttemptExperienceRowEntity::getRowId, AttemptExperienceRowEntity::getXpAwarded)
                    .containsExactly(
                            tuple("criterion-c1", new BigDecimal("45.00")),
                            tuple("criterion-c2", new BigDecimal("35.00")));
            assertThat(criterionScores.findByAttemptIdOrderByCriterionId(fixture.attemptId()))
                    .singleElement()
                    .satisfies(orig -> assertThat(orig.getScore()).isEqualByComparingTo("50.00"));
            assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId()))
                    .extracting(AttemptResultPropagationEntity::getResultRevision)
                    .containsExactly(2, 3);
        });

        // Transaction 5: replay rev3 in a fresh context without duplicating propagation.
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            assertThat(rectifications.apply(rev3Event, rev3Fact, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.APPLIED);
            assertThat(propagations.findByAttemptIdOrderByResultRevisionAsc(fixture.attemptId())).hasSize(2);
        });
    }

    @Test
    void twoConsecutiveGlobalsAfterCriteriaWithAbsentMinimumsFlagReconstructFoldedBaselineAcrossTransactions() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("70.00"), null, 1, Boolean.FALSE),
                ChallengeType.PRACTICAL);

        List<RectifiedCriterion> rev2Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Design",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("75.00"),
                        new BigDecimal("45.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("50.00"),
                        new BigDecimal("20.00"), new BigDecimal("50"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        double mismatchesBefore = mismatchCount();
        UUID rev2Event = UUID.randomUUID();
        GradeRectificationFact rev2Fact = new GradeRectificationFact(
                fixture.attemptId(), 2, new BigDecimal("70.00"), new BigDecimal("65.00"),
                AUDIT_TWO, "Criteria without flag", "42", SUBMITTED_AT, false,
                rev2Criteria, null, null);

        assertThat(rectifications.apply(rev2Event, rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(mismatchCount()).isEqualTo(mismatchesBefore);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(r -> {
            assertThat(r.getScore()).isEqualByComparingTo("65");
            assertThat(r.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });

        // Replay rev2 in a fresh persistence context: null source flag must not cause false conflict.
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            assertThat(rectifications.apply(rev2Event, rev2Fact, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.APPLIED);
        });

        // First global adjustment (rev3) in a fresh context.
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 3, "65.00", "80.00", AUDIT_THREE),
                    ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);
        });

        // Second consecutive global adjustment (rev4) in a fresh context: must fold rev2 + rev3 and keep shares/PASSED.
        txTemplate.executeWithoutResult(status -> {
            entityManager.clear();
            assertThat(rectifications.apply(UUID.randomUUID(), fact(fixture, 4, "80.00", "90.00", AUDIT_FOUR),
                    ChallengeType.PRACTICAL)).isEqualTo(AttemptGradeRectification.APPLIED);
            assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(r -> {
                assertThat(r.getScore()).isEqualByComparingTo("90");
                assertThat(r.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            });
            List<AttemptExperienceRowEntity> rows = experienceRows.findByAttemptIdOrderByPosition(fixture.attemptId());
            assertThat(rows).extracting(AttemptExperienceRowEntity::getRowId)
                    .containsExactly("criterion-c1", "criterion-c2");
            assertThat(rows.get(0).getXpAwarded()).isEqualByComparingTo("62.31");
            assertThat(rows.get(1).getXpAwarded()).isEqualByComparingTo("27.69");
        });
    }

    private double mismatchCount() {
        var counter = meterRegistry.find(AttemptGradeRectification.SOURCE_MISMATCH_METRIC).counter();
        return counter == null ? 0.0d : counter.count();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class RestartPersistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AttemptClosureConfiguration.class, IncomingFactsConfiguration.class,
            ChallengeAccess.class, ChallengeWriteLock.class, ChallengeEditing.class, DefinitionValidation.class,
            AcademicVersions.class, ContentConfirmation.class})
    static class NewServices {
        @Bean
        Clock incomingClock() {
            return Clock.fixed(SUBMITTED_AT, ZoneOffset.UTC);
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AttemptClosureConfiguration.class, AttemptFactTransitions.class, AttemptResolutionDuration.class})
    static class RestartedServices {
        @Bean
        CourseAccessClient restartCourseAccessClient() {
            return (professorId, courseId, organizationId) -> true;
        }

        @Bean
        Clock restartClock() {
            return Clock.fixed(SUBMITTED_AT, ZoneOffset.UTC);
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}

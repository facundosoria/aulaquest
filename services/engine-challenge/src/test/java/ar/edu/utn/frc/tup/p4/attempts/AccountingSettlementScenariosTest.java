package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReadAccess;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** PostgreSQL scenarios for Accounting liquidation confirmation persistence. */
@SpringBootTest(classes = {AccountingSettlementScenariosTest.Persistence.class,
        AccountingSettlementScenariosTest.Services.class},
        properties = "spring.kafka.listener.auto-startup=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountingSettlementScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    static final UUID CONFIRMATION_ID = UUID.fromString("9b2f6c1e-3d4a-4f8b-a1c2-7e5d9f0b3a12");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AccountingSettlementScenariosTest.class);

    @Autowired AccountingRejectionListener listener;
    @Autowired AccountingSettlementRecorder settlements;
    @Autowired AttemptLifeOutcomeQuery lifeOutcomes;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired ChallengeProgressRepository projections;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AttemptGradeRevisionRepository gradeRevisions;
    @Autowired AttemptResultPropagationRepository propagations;
    @MockitoBean(name = "readCourseAccessClient") CourseAccessClient courseAccessClient;
    @MockitoSpyBean AttemptLiquidationConfirmationRepository confirmationRepository;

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
    void cleanDatabase() {
        jdbc.execute("TRUNCATE attempt_result_propagation, attempt_grade_revision, "
                + "attempt_liquidation_confirmation, attempt_liquidation_rejection, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    void persistsConfirmationForCompletedClosureWithoutTouchingAcademicState() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        listener.onMessage(confirmationEnvelope(CONFIRMATION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID));

        assertThat(confirmations.findById(CONFIRMATION_ID)).hasValueSatisfying(confirmation ->
                assertConfirmation(confirmation, closureId, attemptId));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void persistsConfirmationForAbortedClosure() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_ABORTED");

        listener.onMessage(confirmationEnvelope(CONFIRMATION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID));

        assertThat(confirmations.findById(CONFIRMATION_ID)).hasValueSatisfying(confirmation ->
                assertConfirmation(confirmation, closureId, attemptId));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void abortedConfirmationOverSettledAttemptStillRecordsByClosureReference() {
        UUID attemptId = UUID.randomUUID();
        UUID completedId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        listener.onMessage(confirmationEnvelope(CONFIRMATION_ID, completedId, attemptId,
                STUDENT_ID, COURSE_ID));
        // The engine keeps a single active closure per attempt (V9); retire it so the
        // late abort references a second closure row for the same attempt.
        jdbc.execute("UPDATE outbox_event SET deleted_at = NOW() WHERE id = '" + completedId + "'");
        UUID abortedId = closedEvent(attemptId, "CHALLENGE_ABORTED");
        UUID lateId = UUID.randomUUID();
        listener.onMessage(confirmationEnvelope(lateId, abortedId, attemptId, STUDENT_ID, COURSE_ID));

        assertThat(confirmations.findById(CONFIRMATION_ID)).hasValueSatisfying(confirmation ->
                assertConfirmation(confirmation, completedId, attemptId));
        assertThat(confirmations.findById(lateId)).hasValueSatisfying(confirmation ->
                assertConfirmation(confirmation, abortedId, attemptId));
    }

    @Test
    void duplicateRedeliveryIsIdempotent() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        String envelope = confirmationEnvelope(CONFIRMATION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID);

        listener.onMessage(envelope);
        listener.onMessage(envelope);
        settlements.record(CONFIRMATION_ID, closureId, attemptId, STUDENT_ID, COURSE_ID);

        assertThat(confirmations.findAll()).hasSize(1);
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void mismatchedIdentifiersAreParkedWithoutPersisting() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID otherClosureId = closedAttempt(UUID.randomUUID(), "CHALLENGE_ABORTED");

        assertThatThrownBy(() -> listener.onMessage(confirmationEnvelope(UUID.randomUUID(), UUID.randomUUID(), attemptId,
                STUDENT_ID, COURSE_ID)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(confirmationEnvelope(UUID.randomUUID(), closureId, UUID.randomUUID(),
                STUDENT_ID, COURSE_ID)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(confirmationEnvelope(UUID.randomUUID(), closureId, attemptId,
                UUID.randomUUID(), COURSE_ID)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(confirmationEnvelope(UUID.randomUUID(), closureId, attemptId,
                STUDENT_ID, UUID.randomUUID())))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(confirmationEnvelope(UUID.randomUUID(), otherClosureId, attemptId,
                STUDENT_ID, COURSE_ID)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage("not-json"))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        assertThat(confirmations.findAll()).isEmpty();
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void unknownClosureReferenceFailsPermanently() {
        UUID attemptId = UUID.randomUUID();
        closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        assertThatThrownBy(() -> settlements.record(CONFIRMATION_ID, UUID.randomUUID(), attemptId,
                STUDENT_ID, COURSE_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Unknown closure reference");
        assertThat(confirmations.findAll()).isEmpty();
    }

    @Test
    void transientPersistenceFailureRetriesWithoutPartialState() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        String envelope = confirmationEnvelope(CONFIRMATION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID);
        doThrow(new DataAccessResourceFailureException("connection reset"))
                .when(confirmationRepository).insertIfAbsent(any(AttemptLiquidationConfirmationEntity.class));
        try {
            assertThatThrownBy(() -> listener.onMessage(envelope))
                    .isInstanceOf(DataAccessResourceFailureException.class);
            assertThat(confirmations.findAll()).isEmpty();

            reset(confirmationRepository);
            listener.onMessage(envelope);
        } finally {
            reset(confirmationRepository);
        }

        assertThat(confirmations.findById(CONFIRMATION_ID)).hasValueSatisfying(confirmation ->
                assertConfirmation(confirmation, closureId, attemptId));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void lifeOutcomeRemainsPendingUntilAuthoritativeConfirmationForCurrentRevision() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        // 1. Before any Accounting confirmation -> PENDING (revision 1)
        AttemptLifeOutcomeResponse initial = lifeOutcomes.query(
                attemptId, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(initial.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(initial.lifeDelta()).isNull();
        assertThat(initial.resultRevision()).isEqualTo(1);

        // 2. LIQUIDATION_APPLIED without life_delta recorded by this release -> still PENDING (never infers zero)
        listener.onMessage(confirmationEnvelope(UUID.randomUUID(), closureId, attemptId, STUDENT_ID, COURSE_ID));
        AttemptLifeOutcomeResponse afterLegacy = lifeOutcomes.query(
                attemptId, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(afterLegacy.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(afterLegacy.lifeDelta()).isNull();
        assertThat(afterLegacy.resultRevision()).isEqualTo(1);

        // A separate attempt receives the complete event; the legacy identity is not rewritten.
        attemptId = UUID.randomUUID();
        closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        // 3. Authoritative LIQUIDATION_APPLIED with life_delta = -1 and life_reason -> CONFIRMED_LOSS
        String withLifePayload = "{\"correlation_id\":\"" + closureId + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + attemptId
                + "\",\"life_delta\":-1,\"net_life_delta\":-1,\"result_revision\":0,"
                + "\"outcome_version\":1,\"settlement_status\":\"SETTLED\",\"life_reason\":\"LIFE_CONSUMED\"}";
        listener.onMessage("{\"event_id\":\"" + CONFIRMATION_ID + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_APPLIED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:20:03Z\",\"payload\":" + withLifePayload + "}");

        AttemptLifeOutcomeResponse afterClosureConfirm = lifeOutcomes.query(
                attemptId, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(afterClosureConfirm.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_LOSS);
        assertThat(afterClosureConfirm.lifeDelta()).isEqualTo(-1);
        assertThat(afterClosureConfirm.reason()).isEqualTo("LIFE_CONSUMED");
        assertThat(afterClosureConfirm.resultRevision()).isEqualTo(1);
        assertThat(afterClosureConfirm.confirmedAt()).isNotNull();

        // 4. Grade revision 2 applied -> moves to revision 2 and becomes PENDING until LIQUIDATION_ADJUSTED
        UUID revisionId = UUID.randomUUID();
        UUID publicationEventId = UUID.randomUUID();
        gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder()
                .id(revisionId)
                .attemptId(attemptId)
                .source("PRACTICAL")
                .sourceRevision(2)
                .sourceAuditId(UUID.randomUUID().toString())
                .previousQuality(new BigDecimal("40.00"))
                .quality(new BigDecimal("86.00"))
                .reason("Professor regrade")
                .performedByUserId(AUTHOR_ID.toString())
                .rectifiedAt(Instant.parse("2026-10-04T15:25:00Z"))
                .receivedAt(Instant.parse("2026-10-04T15:25:01Z"))
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build());
        propagations.saveAndFlush(AttemptResultPropagationEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .gradeRevisionId(revisionId)
                .resultRevision(2)
                .closureEventId(closureId)
                .eventType("CHALLENGE_RESULT_RECTIFIED")
                .payload("{\"id_user\":\"" + STUDENT_ID + "\"}")
                .status(AttemptResultPropagationEntity.RELEASED)
                .eventId(publicationEventId)
                .createdAt(Instant.parse("2026-10-04T15:25:01Z"))
                .releasedAt(Instant.parse("2026-10-04T15:25:02Z"))
                .build());

        AttemptLifeOutcomeResponse pendingRectification = lifeOutcomes.query(
                attemptId, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(pendingRectification.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(pendingRectification.lifeDelta()).isNull();
        assertThat(pendingRectification.resultRevision()).isEqualTo(2);

        // 5. LIQUIDATION_ADJUSTED with net_life_delta = 0 -> CONFIRMED_NO_LOSS for revision 2
        String adjustedPayload = "{\"correlation_id\":\"" + publicationEventId + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + attemptId
                + "\",\"result_revision\":2,\"coins_delta\":10.00,\"coins_total\":110.00,"
                + "\"life_delta\":1,\"net_life_delta\":0,\"life_reason\":\"RECTIFIED_PASSED\","
                + "\"outcome_version\":2,\"settlement_status\":\"RECTIFIED\"}";
        listener.onMessage("{\"event_id\":\"" + UUID.randomUUID() + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_ADJUSTED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:26:00Z\",\"payload\":" + adjustedPayload + "}");

        AttemptLifeOutcomeResponse confirmedRectification = lifeOutcomes.query(
                attemptId, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(confirmedRectification.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS);
        assertThat(confirmedRectification.lifeDelta()).isZero();
        assertThat(confirmedRectification.reason()).isEqualTo("RECTIFIED_PASSED");
        assertThat(confirmedRectification.resultRevision()).isEqualTo(2);
        assertThat(confirmedRectification.confirmedAt()).isNotNull();
    }

    private void assertConfirmation(AttemptLiquidationConfirmationEntity confirmation,
            UUID closureId, UUID attemptId) {
        assertThat(confirmation.getClosureEventId()).isEqualTo(closureId);
        assertThat(confirmation.getAttemptId()).isEqualTo(attemptId);
        assertThat(confirmation.getReceivedAt()).isNotNull();
    }

    private void assertAcademicStateUntouched(UUID attemptId, UUID closureId) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("100.00");
        assertThat(attempt.getExperience()).isEqualTo(250);
        assertThat(results.findByAttemptId(attemptId)).isPresent();
        assertThat(outbox.findById(closureId)).hasValueSatisfying(event ->
                assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING));
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, attempt.getChallengeId(), COURSE_ID)).isEmpty();
    }

    private UUID closedAttempt(UUID attemptId, String eventType) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());
        UUID versionId = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Confirmation scenario")
                .difficulty(ChallengeDifficulty.MEDIUM)
                .retries(2)
                .approvalThreshold(60)
                .mandatory(true)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build()).getId();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.COMPLETED)
                .authorizationRef("authorization-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .coins(new BigDecimal("100.00"))
                .experience(250)
                .startedAt(BASE_TIME.minusHours(2))
                .submittedAt(BASE_TIME.minusHours(1))
                .completedAt(BASE_TIME.minusHours(1))
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(2))
                .build());
        results.saveAndFlush(AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("86"))
                .idempotencyKey(attemptId.toString())
                .createdBy(STUDENT_ID)
                .evaluatedAt(BASE_TIME.minusHours(1))
                .build());
        UUID closureId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(closureId)
                .aggregateType("Attempt")
                .aggregateId(attemptId)
                .messageKey(STUDENT_ID.toString())
                .eventType(eventType)
                .payload("{\"eventId\":\"" + closureId + "\"}")
                .status(OutboxEventStatus.PENDING)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(1))
                .attemptCount(0)
                .build());
        return closureId;
    }

    private UUID closedEvent(UUID attemptId, String eventType) {
        UUID closureId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(closureId)
                .aggregateType("Attempt")
                .aggregateId(attemptId)
                .messageKey(STUDENT_ID.toString())
                .eventType(eventType)
                .payload("{\"eventId\":\"" + closureId + "\"}")
                .status(OutboxEventStatus.PENDING)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(1))
                .attemptCount(0)
                .build());
        return closureId;
    }

    private String confirmationEnvelope(UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId) {
        String payload = "{\"correlation_id\":\"" + correlationId + "\",\"student_id\":\"" + studentId
                + "\",\"course_id\":\"" + courseId + "\",\"attempt_id\":\"" + attemptId + "\"}";
        return "{\"event_id\":\"" + eventId + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_APPLIED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:20:03Z\",\"payload\":" + payload + "}";
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AttemptClosureConfiguration.class, AttemptLifeOutcomeQuery.class, AttemptReadAccess.class,
            AccountingRejectionListener.class, EventOrganizationGuard.class, PracticalContentConsumerConfig.class})
    static class Services {
        @Bean
        Clock settlementClock() {
            return Clock.systemUTC();
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}

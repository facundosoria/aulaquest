package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidAttemptTimingException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptFinalizationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.Mockito;

/** PostgreSQL reference scenarios for incoming attempt facts and recovery. */
abstract class IncomingFactsScenarios {
    private static final String CORRECTED_EVENT = "CHALLENGE_CORRECTED";
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T12:00:00Z");
    static final BigDecimal QUALITY = new BigDecimal("81.25");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forName("incoming_facts_scenarios");

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ChallengeRepository challenges;
    @Autowired
    ChallengeVersionRepository versions;
    @Autowired
    AttemptRepository attempts;
    @Autowired
    AttemptResultRepository results;
    @Autowired
    ChallengeProgressRepository projections;
    @Autowired
    OutboxEventRepository outbox;
    @Autowired
    PracticalAttemptEventReceiptRepository receipts;
    @MockitoBean
    GatewayPracticalAttemptFinalizationClient practicalFinalization;
    @MockitoBean
    GatewayPracticalCorrectionClient practicalCorrections;
    @MockitoBean
    GatewayPracticalChallengeClient practicalClient;
    @MockitoBean
    GatewayTheoreticalChallengeClient theoretical;

    abstract void applyFinalization(UUID eventId, AttemptFixture attempt, Instant submittedAt, ChallengeType type);

    abstract void correctAttempt(UUID eventId, AttemptFixture attempt, String status, BigDecimal quality,
            ChallengeType type);

    abstract void reconcilePractical();

    abstract void reconcileTheoretical();

    abstract void makeCompletionFail();

    abstract void clearCompletionFailure();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    AnnotationConfigApplicationContext freshContext(Class<?> persistence, Class<?> services) {
        AnnotationConfigApplicationContext restarted = new AnnotationConfigApplicationContext();
        restarted.getEnvironment().getPropertySources().addFirst(new MapPropertySource("postgres-test", Map.of(
                "spring.datasource.url", DATABASE.getJdbcUrl(),
                "spring.datasource.username", DATABASE.getUsername(),
                "spring.datasource.password", DATABASE.getPassword(),
                "spring.datasource.driver-class-name", "org.postgresql.Driver",
                "spring.jpa.database-platform", "org.hibernate.dialect.PostgreSQLDialect",
                "spring.jpa.hibernate.ddl-auto", "validate",
                "spring.flyway.enabled", "true",
                "spring.jpa.show-sql", "false",
                "spring.main.web-application-type", "none",
                "eureka.client.enabled", "false")));
        restarted.register(persistence, services);
        restarted.refresh();
        return restarted;
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE practical_attempt_event_receipt, outbox_event, challenge_progress, attempt_result, "
                + "attempt, challenge_version, challenge CASCADE");
    }

    @AfterEach
    void clearFailureStub() {
        clearCompletionFailure();
    }

    @Test
    void gradeFirstReceiptSurvivesATransactionBoundaryAndIsAppliedOnceAfterSubmission() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID gradeEvent = UUID.randomUUID();
        UUID finalizationEvent = UUID.randomUUID();

        correctAttempt(gradeEvent, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt -> {
            assertThat(receipt.isProcessed()).isFalse();
            assertThat(receipt.getQuality()).isEqualByComparingTo(QUALITY);
        });

        applyFinalization(finalizationEvent, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);
        applyFinalization(finalizationEvent, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);
        correctAttempt(gradeEvent, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThat(receipts.findById(finalizationEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), false)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(GradingMode.class)
    void compilationFailureClosesWithZeroAndReplaysDoNotDuplicateClosure(GradingMode mode) {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        setVersionGradingMode(fixture, mode);
        UUID eventId = UUID.randomUUID();

        correctAttempt(eventId, fixture, "NO_COMPILE", null, ChallengeType.PRACTICAL);
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        applyFinalization(UUID.randomUUID(), fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);
        correctAttempt(eventId, fixture, "NO_COMPILE", null, ChallengeType.PRACTICAL);
        correctAttempt(UUID.randomUUID(), fixture, "NO_COMPILE", null, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
            assertThat(attempt.getCompletedAt()).isNotNull();
            assertThat(attempt.getPracticalCorrectionReason()).isEqualTo("NO_COMPILE");
        });
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, fixture.challengeId(), COURSE_ID)).isPresent();
    }

    @Test
    void correctionErrorKeepsAttemptOpenWithoutGradeAndAllowsLaterCompilationFailure() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);

        correctAttempt(UUID.randomUUID(), fixture, "ERROR", null, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
            assertThat(attempt.getCompletedAt()).isNull();
            assertThat(attempt.getPracticalCorrectionReason()).isEqualTo("ERROR");
        });
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();

        correctAttempt(UUID.randomUUID(), fixture, "NO_COMPILE", null, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.COMPLETED);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo(BigDecimal.ZERO));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void invalidCorrectionDoesNotPersistAReceiptOrChangeTheAttempt(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.SUBMITTED);
        for (BigDecimal quality : Arrays.asList(null, new BigDecimal("-0.01"),
                new BigDecimal("100.01"), new BigDecimal("81.251"))) {
            UUID eventId = UUID.randomUUID();
            assertThatThrownBy(() -> correctAttempt(eventId, fixture, "COMPLETED", quality, type))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(receipts.findById(eventId)).isEmpty();
        }
        UUID ungradedEvent = UUID.randomUUID();
        assertThatThrownBy(() -> correctAttempt(ungradedEvent, fixture, "ERROR", QUALITY, type))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(receipts.findById(ungradedEvent)).isEmpty();
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, fixture.challengeId(), COURSE_ID)).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void submissionBeforeStartKeepsTheDeferredGradeRetryable(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);
        UUID gradeEvent = UUID.randomUUID();
        UUID submissionEvent = UUID.randomUUID();
        correctAttempt(gradeEvent, fixture, "COMPLETED", QUALITY, type);

        assertThatThrownBy(() -> applyFinalization(submissionEvent, fixture, SUBMITTED_AT.minusSeconds(601), type))
                .isInstanceOf(InvalidAttemptTimingException.class);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.STARTED);
            assertThat(attempt.getSubmittedAt()).isNull();
            assertThat(attempt.getResolutionDurationSeconds()).isNull();
        });
        assertThat(receipts.findById(submissionEvent)).isEmpty();
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isFalse());
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();

        applyFinalization(submissionEvent, fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
            assertThat(attempt.getResolutionDurationSeconds()).isEqualTo(600L);
        });
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThat(results.findByAttemptId(fixture.attemptId())).isPresent();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void submissionAfterVersionDeadlineIsMarkedLate(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);
        setVersionDueDate(fixture, SUBMITTED_AT.minusSeconds(1));

        applyFinalization(UUID.randomUUID(), fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getIsLate()).isTrue();
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", QUALITY, type);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload())
                .contains("\"late\":true");
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void submissionWithoutDeadlineIsNeverLate(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);

        applyFinalization(UUID.randomUUID(), fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getIsLate()).isFalse();
        correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", QUALITY, type);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload())
                .contains("\"late\":false");
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void submissionExactlyAtDeadlineIsOnTime(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);
        setVersionDueDate(fixture, SUBMITTED_AT);

        applyFinalization(UUID.randomUUID(), fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getIsLate()).isFalse();
    }

    /** Verifies that a submission past due date under REJECT policy
     * transitions to FAILED with EXPIRED reason and records receipt.
     * Also asserts that idempotent replays with the same eventId succeed.
     * @param type challenge type (PRACTICAL or THEORETICAL)
     */
    @ParameterizedTest
    @DisplayName("Submission past due date under REJECT closes attempt as EXPIRED")
    @EnumSource(ChallengeType.class)
    void submissionPastDueDateUnderRejectPolicyClosesAttemptAsExpired(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);
        setVersionDueDate(fixture, SUBMITTED_AT.minusSeconds(1));
        setVersionLatePolicy(fixture, LatePolicy.REJECT, null);
        UUID eventId = UUID.randomUUID();

        applyFinalization(eventId, fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");
            assertThat(attempt.getIsLate()).isTrue();
            assertThat(attempt.getSubmittedAt()).isNotNull();
            assertThat(attempt.getCompletedAt()).isNotNull();
            assertThat(attempt.getResolutionDurationSeconds()).isNotNull();
        });
        assertThat(receipts.findById(eventId)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload())
                .contains("\"closure_reason\":\"EXPIRED\"")
                .contains("\"late\":true");

        // Idempotent reprocessing with the same eventId
        applyFinalization(eventId, fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.FAILED);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void aCorrectionEventCannotBeReusedForAnotherAttempt(ChallengeType type) {
        AttemptFixture first = createAttempt(type, AttemptStatus.SUBMITTED);
        AttemptFixture second = createAttempt(type, AttemptStatus.SUBMITTED);
        UUID eventId = UUID.randomUUID();
        correctAttempt(eventId, first, "COMPLETED", QUALITY, type);
        String firstPayload = businessEvents(outbox.findByAggregateId(first.attemptId())).getFirst().getPayload();

        assertThatThrownBy(() -> correctAttempt(eventId, second, "COMPLETED", QUALITY, type))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reused with different content");

        assertThat(receipts.findById(eventId)).hasValueSatisfying(receipt ->
                assertThat(receipt.getAttemptId()).isEqualTo(first.attemptId()));
        assertThat(businessEvents(outbox.findByAggregateId(first.attemptId()))).singleElement().satisfies(event ->
                assertThat(event.getPayload()).isEqualTo(firstPayload));
        assertThat(attempts.findById(second.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(results.findByAttemptId(second.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(second.attemptId()))).isEmpty();
    }

    @Test
    void semanticDuplicateGradeIsRecordedButConflictingGradesFailClosed() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        UUID firstGrade = UUID.randomUUID();
        UUID duplicateGrade = UUID.randomUUID();
        UUID finalizationEvent = UUID.randomUUID();
        setSubmittedAt(fixture, SUBMITTED_AT);
        applyFinalization(finalizationEvent, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);
        correctAttempt(firstGrade, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        correctAttempt(duplicateGrade, fixture, "COMPLETED", new BigDecimal("81.250"), ChallengeType.PRACTICAL);

        assertThat(receipts.findById(duplicateGrade)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThatThrownBy(() -> correctAttempt(firstGrade, fixture, "COMPLETED", BigDecimal.TEN,
                ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reused with different content");
        assertThatThrownBy(() -> correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", BigDecimal.TEN,
                ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not awaiting");
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(3);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @Test
    void lateSubmissionAndCorrectionForFailedAttemptAreAcknowledgedWithoutResurrection() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.FAILED);
        AttemptEntity failed = attempts.findById(fixture.attemptId()).orElseThrow();
        failed.setClosureReason("EXPIRED");
        attempts.saveAndFlush(failed);

        UUID finalizationEvent = UUID.randomUUID();
        UUID correctionEvent = UUID.randomUUID();
        applyFinalization(finalizationEvent, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);
        correctAttempt(correctionEvent, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow())
                .satisfies(attempt -> {
                    assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
                    assertThat(attempt.getSubmittedAt()).isNull();
                    assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");
                });
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(2);
        assertThat(results.findByAttemptId(fixture.attemptId()))
                .isPresent()
                .hasValueSatisfying(result -> {
                    assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
                    assertThat(result.getScore()).isEqualByComparingTo("81");
                });
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, fixture.challengeId(), COURSE_ID)).isPresent();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    @Test
    void failedDeferredGradeApplicationRollsBackAndCanBeRetried() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID gradeEvent = UUID.randomUUID();
        UUID finalizationEvent = UUID.randomUUID();
        correctAttempt(gradeEvent, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);
        makeCompletionFail();

        assertThatThrownBy(() -> applyFinalization(finalizationEvent, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(receipts.findById(finalizationEvent)).isEmpty();
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isFalse());
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();

        clearCompletionFailure();
        applyFinalization(finalizationEvent, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(receipts.findById(gradeEvent)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertThat(receipts.findById(finalizationEvent)).isPresent();
        assertThat(results.findByAttemptId(fixture.attemptId())).isPresent();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @Test
    void recoveryReadRacingWithKafkaCorrectionKeepsOneTerminalEffect() throws Exception {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        setSubmittedAt(fixture, SUBMITTED_AT);
        CountDownLatch recoveryReadStarted = new CountDownLatch(1);
        CountDownLatch releaseRecovery = new CountDownLatch(1);
        doAnswer(invocation -> {
            recoveryReadStarted.countDown();
            if (!releaseRecovery.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release practical recovery read");
            }
            return Optional.of(new PracticalCorrectionResponse(fixture.attemptId(), "COMPLETED", QUALITY));
        }).when(practicalCorrections).find(fixture.attemptId(), TestOrganizations.TEST_ORGANIZATION);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var recovery = executor.submit(this::reconcilePractical);
            assertThat(recoveryReadStarted.await(10, TimeUnit.SECONDS)).isTrue();
            correctAttempt(UUID.randomUUID(), fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);
            releaseRecovery.countDown();
            recovery.get(20, TimeUnit.SECONDS);
        } finally {
            releaseRecovery.countDown();
        }

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true))
                .filteredOn(receipt -> CORRECTED_EVENT.equals(receipt.getEventType()))
                .hasSize(2);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @Test
    void fractionalSubmissionInstantsUseTheSystemZoneAndPersistWholeSecondDurationsForBothTypes() {
        Instant fractionalSubmission = Instant.parse("2026-09-27T12:00:00.123456Z");
        for (ChallengeType type : List.of(ChallengeType.PRACTICAL, ChallengeType.THEORETICAL)) {
            AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);

            applyFinalization(UUID.randomUUID(), fixture, fractionalSubmission, type);

            AttemptEntity submitted = attempts.findById(fixture.attemptId()).orElseThrow();
            assertThat(submitted.getSubmittedAt())
                    .isEqualTo(LocalDateTime.ofInstant(fractionalSubmission, ZoneId.systemDefault()));
            assertThat(submitted.getResolutionDurationSeconds()).isEqualTo(600L);
        }
    }

    @Test
    void theoreticalReconciliationUsesTheTheoreticalFactsAndTheSameClosure() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.STARTED);
        Mockito.when(theoretical.findSubmission(any(), any())).thenReturn(Optional.of(SUBMITTED_AT));
        Mockito.when(theoretical.findCorrection(any(), any())).thenReturn(Optional.of(
                new TheoreticalCorrectionResponse(
                        fixture.attemptId(), "COMPLETED", QUALITY)));

        reconcileTheoretical();

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(2);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    /** Runs enough theoretical sweeps to reach every page of candidates in the shared database. */
    private void reconcileEveryTheoreticalPage() {
        for (int round = 0; round < 4; round++) {
            reconcileTheoretical();
        }
    }

    @Test
    void aTheoreticalAttemptTema04LostIsCancelledAndItsClosureIsQueuedOnce() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.STARTED);
        Mockito.when(theoretical.findSubmission(eq(fixture.attemptId()), any())).thenReturn(Optional.empty());
        Mockito.when(theoretical.isAttemptMissing(eq(fixture.attemptId()), any())).thenReturn(true);

        reconcileEveryTheoreticalPage();
        reconcileEveryTheoreticalPage();

        AttemptEntity closed = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(closed.getClosureReason()).isEqualTo("CANCELLED");
        assertThat(closed.getCompletedAt()).isNotNull();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())))
                .extracting(OutboxEventEntity::getEventType)
                .containsExactly("CHALLENGE_ABORTED");
    }

    @Test
    void aLostTheoreticalAttemptNoLongerCountsAsOpen() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.STARTED);
        Mockito.when(theoretical.findSubmission(eq(fixture.attemptId()), any())).thenReturn(Optional.empty());
        Mockito.when(theoretical.isAttemptMissing(eq(fixture.attemptId()), any())).thenReturn(true);

        reconcileEveryTheoreticalPage();

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isNotIn(AttemptStatus.STARTED, AttemptStatus.PROVISIONING);
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
    }

    @Test
    void aTheoreticalAttemptStillHeldByTema04KeepsWaitingWithoutSubmission() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.STARTED);
        Mockito.when(theoretical.findSubmission(eq(fixture.attemptId()), any())).thenReturn(Optional.empty());
        Mockito.when(theoretical.isAttemptMissing(eq(fixture.attemptId()), any())).thenReturn(false);

        reconcileEveryTheoreticalPage();

        AttemptEntity waiting = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(waiting.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(waiting.getClosureReason()).isNull();
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    @Test
    void aSubmittedTheoreticalAttemptIsNeverCancelledAsLost() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        Mockito.when(theoretical.findCorrection(eq(fixture.attemptId()), any())).thenReturn(Optional.empty());
        Mockito.when(theoretical.isAttemptMissing(eq(fixture.attemptId()), any())).thenReturn(true);

        reconcileEveryTheoreticalPage();

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
    }

    /**
     * Verifies that practical attempt reconciliation recovers an attempt from STARTED
     * to COMPLETED when Kafka events (ATTEMPT_FINALIZED and CHALLENGE_CORRECTED) never arrived.
     */
    @Test
    @DisplayName("Practical reconciliation recovers attempt to COMPLETED when Kafka events never arrived")
    void practicalReconciliationRecoversAttemptWhenKafkaEventsNeverArrived() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        org.mockito.Mockito.when(practicalFinalization.findSubmission(fixture.attemptId(),
                TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(SUBMITTED_AT));
        org.mockito.Mockito.when(practicalCorrections.find(fixture.attemptId(),
                TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(
                new PracticalCorrectionResponse(fixture.attemptId(), "COMPLETED", QUALITY)));

        reconcilePractical();

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(2);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
    }

    @Test
    void repeatedFinalizationAndCorrectionFromTopic05DoesNotAlterOutcomeOrGenerateSecondClosure() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.STARTED);
        UUID finalizationEventId = UUID.randomUUID();
        UUID correctionEventId = UUID.randomUUID();

        applyFinalization(finalizationEventId, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);
        correctAttempt(correctionEventId, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.COMPLETED);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        String initialClosurePayload = businessEvents(outbox.findByAggregateId(fixture.attemptId()))
                .getFirst().getPayload();

        // 1. Re-send finalization: identical event ID (Kafka at-least-once replay)
        applyFinalization(finalizationEventId, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);

        // 2. Re-send finalization: semantic duplicate with new event ID and identical timestamp
        UUID duplicateFinalizationId = UUID.randomUUID();
        applyFinalization(duplicateFinalizationId, fixture, SUBMITTED_AT, ChallengeType.PRACTICAL);

        // 3. Re-send correction: identical event ID (Kafka at-least-once replay)
        correctAttempt(correctionEventId, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        // 4. Re-send correction: semantic duplicate with new event ID and identical status/score
        UUID duplicateCorrectionId = UUID.randomUUID();
        correctAttempt(duplicateCorrectionId, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        // Outcome must remain unchanged
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.COMPLETED);

        // Exactly one result entity exists with original score (no duplicate grade)
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attempt_result WHERE attempt_id = ?",
                Integer.class, fixture.attemptId())).isEqualTo(1);

        // Exactly one outbox event exists with original payload (no duplicate closure)
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload())
                .isEqualTo(initialClosurePayload);

        // All event receipts are saved and processed
        assertThat(receipts.findById(finalizationEventId))
                .hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
        assertThat(receipts.findById(duplicateFinalizationId))
                .hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
        assertThat(receipts.findById(correctionEventId))
                .hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
        assertThat(receipts.findById(duplicateCorrectionId))
                .hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
    }

    AttemptFixture createAttempt(ChallengeType type, AttemptStatus status) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(AUTHOR_ID)
                .type(type)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(AUTHOR_ID)
                .createdAt(LocalDateTime.of(2026, 9, 26, 10, 0))
                .build());
        versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Incoming facts scenario")
                .difficulty(ChallengeDifficulty.BASIC)
                .mandatory(false)
                .retries(1)
                .approvalThreshold(60)
                .createdBy(AUTHOR_ID)
                .createdAt(LocalDateTime.of(2026, 9, 26, 10, 0))
                .build());
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(COURSE_ID)
                .status(status)
                .attemptNumber(1)
                .effectiveRetries(1)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .startedAt(LocalDateTime.ofInstant(SUBMITTED_AT.minusSeconds(600), ZoneId.systemDefault()))
                .submittedAt(status == AttemptStatus.SUBMITTED
                        ? LocalDateTime.ofInstant(SUBMITTED_AT, ZoneId.systemDefault()) : null)
                .createdBy(STUDENT_ID)
                .createdAt(LocalDateTime.ofInstant(SUBMITTED_AT.minusSeconds(600), ZoneId.systemDefault()))
                .build());
        return new AttemptFixture(attemptId, challengeId);
    }

    private void setSubmittedAt(AttemptFixture fixture, Instant submittedAt) {
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setSubmittedAt(LocalDateTime.ofInstant(submittedAt, ZoneId.systemDefault()));
        attempts.saveAndFlush(attempt);
    }

    private void setExpiresAt(AttemptFixture fixture, Instant expiresAt) {
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault()));
        attempts.saveAndFlush(attempt);
    }

    /** Verifies that a submission past the personal timer under REJECT policy
     * closes the attempt even when the version has no due date. This is the
     * state left by MARK_LATE: the timer expired, the attempt stayed STARTED,
     * and the late delivery must be rejected against the effective deadline.
     * @param type challenge type (PRACTICAL or THEORETICAL)
     */
    @ParameterizedTest
    @DisplayName("Submission past the personal timer under REJECT closes the attempt without a due date")
    @EnumSource(ChallengeType.class)
    void submissionPastPersonalTimerUnderRejectPolicyClosesAttemptAsExpired(ChallengeType type) {
        AttemptFixture fixture = createAttempt(type, AttemptStatus.STARTED);
        setExpiresAt(fixture, SUBMITTED_AT.minusSeconds(1));
        setVersionLatePolicy(fixture, LatePolicy.REJECT, null);
        UUID eventId = UUID.randomUUID();

        applyFinalization(eventId, fixture, SUBMITTED_AT, type);

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow()).satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
            assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");
            assertThat(attempt.getIsLate()).isTrue();
            assertThat(attempt.getSubmittedAt()).isNotNull();
            assertThat(attempt.getCompletedAt()).isNotNull();
        });
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload())
                .contains("\"closure_reason\":\"EXPIRED\"")
                .contains("\"cause\":\"LATE_DELIVERY_REJECTED\"");
    }

    void setVersionDueDate(AttemptFixture fixture, Instant dueDate) {
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        ChallengeVersionEntity version =
                versions.findById(attempt.getChallengeVersionId()).orElseThrow();
        version.setDueDate(LocalDateTime.ofInstant(dueDate, ZoneId.systemDefault()));
        versions.saveAndFlush(version);
    }

    void setVersionLatePolicy(AttemptFixture fixture, LatePolicy policy, Integer percent) {
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        ChallengeVersionEntity version =
                versions.findById(attempt.getChallengeVersionId()).orElseThrow();
        version.setLatePolicy(policy);
        version.setLatePenaltyPercent(percent);
        versions.saveAndFlush(version);
    }

    /** Configures the grading mode on an attempt's pinned version.
     * @param fixture attempt fixture
     * @param gradingMode target grading mode
     */
    void setVersionGradingMode(AttemptFixture fixture, GradingMode gradingMode) {
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        ChallengeVersionEntity version =
                versions.findById(attempt.getChallengeVersionId()).orElseThrow();
        version.setGradingMode(gradingMode);
        versions.saveAndFlush(version);
    }

    /** Verifies that a completed theoretical correction closes an attempt with MANUAL grading mode
     * without stopping at PENDING_MANUAL.
     */
    @Test
    void theoreticalCompletedCorrectionWithManualGradingModeClosesAttemptWithoutPendingManual() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        setVersionGradingMode(fixture, GradingMode.MANUAL);
        UUID eventId = UUID.randomUUID();

        correctAttempt(eventId, fixture, "COMPLETED", QUALITY, ChallengeType.THEORETICAL);

        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCompletedAt()).isNotNull();
        assertThat(attempt.getCoins()).isNotNull();
        assertThat(attempt.getExperience()).isNotNull();
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            assertThat(result.getScore()).isEqualByComparingTo("81");
        });
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, fixture.challengeId(), COURSE_ID)).isPresent();
        assertThat(receipts.findById(eventId)).hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
    }

    /** Verifies that a completed theoretical correction closes an attempt with MIXED grading mode
     * without stopping at PENDING_MANUAL.
     */
    @Test
    void theoreticalCompletedCorrectionWithMixedGradingModeClosesAttemptWithoutPendingManual() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        setVersionGradingMode(fixture, GradingMode.MIXED);
        UUID eventId = UUID.randomUUID();

        correctAttempt(eventId, fixture, "COMPLETED", QUALITY, ChallengeType.THEORETICAL);

        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCompletedAt()).isNotNull();
        assertThat(attempt.getCoins()).isNotNull();
        assertThat(attempt.getExperience()).isNotNull();
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
            assertThat(result.getScore()).isEqualByComparingTo("81");
        });
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, fixture.challengeId(), COURSE_ID)).isPresent();
        assertThat(receipts.findById(eventId)).hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
    }

    /** Verifies that a practical attempt with MANUAL grading mode transitions to PENDING_MANUAL
     * awaiting professor grading in Motor, without premature rewards or closure outbox event.
     */
    @Test
    void practicalCompletedCorrectionWithManualGradingModeStaysPendingManual() {
        AttemptFixture fixture = createAttempt(ChallengeType.PRACTICAL, AttemptStatus.SUBMITTED);
        setVersionGradingMode(fixture, GradingMode.MANUAL);
        UUID eventId = UUID.randomUUID();

        correctAttempt(eventId, fixture, "COMPLETED", QUALITY, ChallengeType.PRACTICAL);

        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);
        assertThat(attempt.getCompletedAt()).isNull();
        assertThat(attempt.getCoins()).isNull();
        assertThat(attempt.getExperience()).isNull();
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, fixture.challengeId(), COURSE_ID)).isEmpty();
        assertThat(receipts.findById(eventId)).hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
    }

    /** Verifies that replaying a correction fact with the same eventId is idempotent
     * on real PostgreSQL, keeping the completed status and avoiding duplicate results or closure events.
     */
    @Test
    void theoreticalCompletedCorrectionReplayOfSameEventIdIsIdempotent() {
        AttemptFixture fixture = createAttempt(ChallengeType.THEORETICAL, AttemptStatus.SUBMITTED);
        setVersionGradingMode(fixture, GradingMode.MANUAL);
        UUID eventId = UUID.randomUUID();

        correctAttempt(eventId, fixture, "COMPLETED", QUALITY, ChallengeType.THEORETICAL);

        AttemptEntity firstPass = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(firstPass.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result ->
                assertThat(result.getScore()).isEqualByComparingTo("81"));
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        String initialClosurePayload = businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload();

        // 1. Replay exact same eventId
        correctAttempt(eventId, fixture, "COMPLETED", QUALITY, ChallengeType.THEORETICAL);

        // 2. Replay semantic duplicate with a new eventId but identical status and quality
        UUID duplicateEventId = UUID.randomUUID();
        correctAttempt(duplicateEventId, fixture, "COMPLETED", QUALITY, ChallengeType.THEORETICAL);

        // State must remain exactly as after first completion
        AttemptEntity secondPass = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(secondPass.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attempt_result WHERE attempt_id = ?",
                Integer.class, fixture.attemptId())).isEqualTo(1);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).hasSize(1);
        assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId())).getFirst().getPayload())
                .isEqualTo(initialClosurePayload);
        assertThat(receipts.findById(eventId)).hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
        assertThat(receipts.findById(duplicateEventId)).hasValueSatisfying(r -> assertThat(r.isProcessed()).isTrue());
    }

    record AttemptFixture(UUID attemptId, UUID challengeId) {
    }
}

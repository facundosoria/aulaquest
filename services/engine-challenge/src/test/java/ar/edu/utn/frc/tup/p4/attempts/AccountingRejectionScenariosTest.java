package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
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
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeHoldReleaseEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeHoldReleaseRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** PostgreSQL scenarios for Accounting liquidation rejection persistence. */
@SpringBootTest(classes = {AccountingRejectionScenariosTest.Persistence.class,
        AccountingRejectionScenariosTest.Services.class},
        properties = "spring.kafka.listener.auto-startup=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountingRejectionScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    static final UUID REJECTION_ID = UUID.fromString("9b2f6c1e-3d4a-4f8b-a1c2-7e5d9f0b3a12");
    static final String LIFE_HOLD_ID = "4b7d1f60-9c2e-4a11-8f5d-2e6a1c9b0d33";
    static final String TECHNICAL_RELEASE = "TECHNICAL_RESERVATION_RELEASE";
    static final String TECHNICAL_FAILURE = "TECHNICAL_FAILURE";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AccountingRejectionScenariosTest.class);

    @Autowired ApplicationContext context;
    @Autowired AccountingRejectionListener listener;
    @Autowired AccountingRejectionRecorder recorder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired ChallengeProgressRepository projections;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationRejectionRepository rejections;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired AttemptLifeHoldReleaseRepository lifeHoldReleases;
    @MockitoBean CourseAccessClient courseAccessClient;
    @MockitoSpyBean AttemptLiquidationRejectionRepository rejectionRepository;
    @MockitoSpyBean AttemptLifeHoldReleaseRepository lifeHoldReleaseRepository;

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
        jdbc.execute("TRUNCATE attempt_liquidation_rejection, attempt_liquidation_confirmation, "
                + "attempt_life_hold_release, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    void rejectionSliceRegistersTheAccountingListenerWithoutSchedulers() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        assertThat(context.getBeansOfType(AccountingRejectionListener.class)).hasSize(1);
        context.getBeansOfType(KafkaListenerEndpointRegistry.class).values().forEach(registry ->
                assertThat(registry.getListenerContainers()).singleElement().satisfies(container -> {
                    assertThat(container.getListenerId()).isEqualTo("accounting-rejection");
                    assertThat(container.isRunning()).isFalse();
                }));
    }

    @Test
    void persistsRejectionForCompletedClosureWithoutTouchingAcademicState() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, "INVALID_PAYLOAD", "[\"resources\"]"));

        assertThat(rejections.findById(REJECTION_ID)).hasValueSatisfying(rejection ->
                assertRejection(rejection, closureId, attemptId, "INVALID_PAYLOAD", "[\"resources\"]"));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void persistsRejectionForAbortedClosureWithoutInvalidFields() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_ABORTED");

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null));

        assertThat(rejections.findById(REJECTION_ID)).hasValueSatisfying(rejection ->
                assertRejection(rejection, closureId, attemptId, "ACCOUNT_NOT_FOUND", null));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void persistsAlreadySettledRejectionForDisapprovedDuplicate() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, "ATTEMPT_ALREADY_SETTLED", null));

        assertThat(rejections.findById(REJECTION_ID)).hasValueSatisfying(rejection ->
                assertRejection(rejection, closureId, attemptId, "ATTEMPT_ALREADY_SETTLED", null));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void duplicateRedeliveryIsIdempotent() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        String envelope = rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, "ACCOUNT_INACTIVE", null);

        listener.onMessage(envelope);
        listener.onMessage(envelope);
        recorder.record(REJECTION_ID, closureId, attemptId, STUDENT_ID, COURSE_ID, "ACCOUNT_INACTIVE", null);

        assertThat(rejections.findAll()).hasSize(1);
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void technicalFailurePublishesTheSameClosureAgainAfterAWait() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = publishedClosure(attemptId, "CHALLENGE_ABORTED");
        String payload = outbox.findById(closureId).orElseThrow().getPayload();
        LocalDateTime before = utcNow();

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null));

        assertThat(rejections.findById(REJECTION_ID)).hasValueSatisfying(rejection ->
                assertRejection(rejection, closureId, attemptId, TECHNICAL_FAILURE, null));
        assertResendScheduled(closureId, before, 60);
        assertThat(outbox.findById(closureId).orElseThrow().getPayload()).isEqualTo(payload);
        assertThat(outbox.findAll()).hasSize(1);
        assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void technicalFailureKeepsItsResendWhicheverComesFirstWithThePublisherAcknowledgment(
            boolean beforeAcknowledgment) {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        String rejection = rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null);
        AtomicReference<OutboxEventStatus> statusWhenAnswered = new AtomicReference<>();
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenAnswer(sent -> {
            if (beforeAcknowledgment) {
                // Accounting read the closure and answered before the publisher stored its acknowledgment.
                statusWhenAnswered.set(outbox.findById(closureId).orElseThrow().getStatus());
                listener.onMessage(rejection);
            }
            return CompletableFuture.completedFuture(null);
        });
        OutboxPublisher publisher = new OutboxPublisher(outbox, kafka, Clock.systemUTC(), transactionManager,
                OutboxPublisher.TOPIC_RESULTS);
        LocalDateTime before = utcNow();

        publisher.publishPendingEvents();
        if (!beforeAcknowledgment) {
            statusWhenAnswered.set(outbox.findById(closureId).orElseThrow().getStatus());
            listener.onMessage(rejection);
        }

        assertThat(statusWhenAnswered.get()).isEqualTo(beforeAcknowledgment
                ? OutboxEventStatus.PUBLISHING : OutboxEventStatus.PUBLISHED);
        assertResendScheduled(closureId, before, 60);
        // The redelivered answer is a duplicate and leaves the scheduled resend as it is.
        listener.onMessage(rejection);
        assertResendScheduled(closureId, before, 60);
        verify(kafka, times(1)).send(any(ProducerRecord.class));
    }

    @Test
    void technicalFailureStopsResendingAfterThreeTries() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = publishedClosure(attemptId, "CHALLENGE_COMPLETED");
        String first = rejectionEnvelope(UUID.randomUUID(), closureId, attemptId,
                STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null);

        for (long delay : new long[] {60, 120, 240}) {
            String answer = delay == 60 ? first : rejectionEnvelope(UUID.randomUUID(), closureId, attemptId,
                    STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null);
            LocalDateTime before = utcNow();
            listener.onMessage(answer);
            assertResendScheduled(closureId, before, delay);
            markPublished(closureId);
            // A redelivered answer is the same rejection: it never schedules another resend.
            listener.onMessage(first);
            assertThat(outbox.findById(closureId).orElseThrow().getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
        }
        listener.onMessage(rejectionEnvelope(UUID.randomUUID(), closureId, attemptId,
                STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null));

        assertThat(rejections.countByClosureEventIdAndReason(closureId, TECHNICAL_FAILURE)).isEqualTo(4);
        assertThat(outbox.findById(closureId).orElseThrow().getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
    }

    @Test
    void technicalFailureLeavesAClosureThePublisherWillDeliverAgain() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        // A send that timed out but reached Kafka: the publisher already scheduled another one.
        LocalDateTime retryAt = utcNow().plusSeconds(10).truncatedTo(ChronoUnit.MILLIS);
        jdbc.update("UPDATE outbox_event SET attempt_count = 1, publish_at = ? WHERE id = ?", retryAt, closureId);

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null));

        assertThat(rejections.findById(REJECTION_ID)).isPresent();
        assertThat(outbox.findById(closureId)).hasValueSatisfying(closure -> {
            assertThat(closure.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
            assertThat(closure.getPublishAt()).isEqualTo(retryAt);
        });
    }

    @Test
    void technicalFailureOfAConfirmedClosureIsNotSentAgain() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = publishedClosure(attemptId, "CHALLENGE_COMPLETED");
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closureId,
                attemptId, Instant.now()));

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, TECHNICAL_FAILURE, null));

        assertThat(rejections.findById(REJECTION_ID)).isPresent();
        assertThat(outbox.findById(closureId).orElseThrow().getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
    }

    @Test
    void businessRejectionOfAPublishedClosureIsNotSentAgain() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = publishedClosure(attemptId, "CHALLENGE_COMPLETED");

        listener.onMessage(rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, "ATTEMPT_ALREADY_SETTLED", null));

        assertThat(rejections.findById(REJECTION_ID)).isPresent();
        assertThat(outbox.findById(closureId)).hasValueSatisfying(closure -> {
            assertThat(closure.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
            assertThat(closure.getPublishAt()).isNull();
        });
    }

    @Test
    void mismatchedIdentifiersAreParkedWithoutPersisting() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID otherClosureId = closedAttempt(UUID.randomUUID(), "CHALLENGE_ABORTED");

        assertThatThrownBy(() -> listener.onMessage(rejectionEnvelope(UUID.randomUUID(), UUID.randomUUID(), attemptId,
                STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(rejectionEnvelope(UUID.randomUUID(), closureId, UUID.randomUUID(),
                STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(rejectionEnvelope(UUID.randomUUID(), closureId, attemptId,
                UUID.randomUUID(), COURSE_ID, "ACCOUNT_NOT_FOUND", null)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(rejectionEnvelope(UUID.randomUUID(), closureId, attemptId,
                STUDENT_ID, UUID.randomUUID(), "ACCOUNT_NOT_FOUND", null)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(rejectionEnvelope(UUID.randomUUID(), otherClosureId, attemptId,
                STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null)))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage("not-json"))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        listener.onMessage(unrelatedEnvelope());

        assertThat(rejections.findAll()).isEmpty();
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void unknownClosureReferenceFailsPermanently() {
        UUID attemptId = UUID.randomUUID();
        closedAttempt(attemptId, "CHALLENGE_COMPLETED");

        assertThatThrownBy(() -> recorder.record(REJECTION_ID, UUID.randomUUID(), attemptId,
                STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Unknown closure reference");
        assertThat(rejections.findAll()).isEmpty();
    }

    @Test
    void transientPersistenceFailureRetriesWithoutPartialState() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        String envelope = rejectionEnvelope(REJECTION_ID, closureId, attemptId,
                STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null);
        doThrow(new DataAccessResourceFailureException("connection reset"))
                .when(rejectionRepository).insertIfAbsent(any(AttemptLiquidationRejectionEntity.class));
        try {
            assertThatThrownBy(() -> listener.onMessage(envelope))
                    .isInstanceOf(DataAccessResourceFailureException.class);
            assertThat(rejections.findAll()).isEmpty();

            reset(rejectionRepository);
            listener.onMessage(envelope);
        } finally {
            reset(rejectionRepository);
        }

        assertThat(rejections.findById(REJECTION_ID)).hasValueSatisfying(rejection ->
                assertRejection(rejection, closureId, attemptId, "ACCOUNT_NOT_FOUND", null));
        assertAcademicStateUntouched(attemptId, closureId);
    }

    @Test
    void concurrentDuplicateInsertIsIgnored() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID racingEventId = UUID.randomUUID();
        // The pre-check misses the racing row; the atomic insert must still ignore the duplicate.
        doReturn(false).when(rejectionRepository).existsById(racingEventId);
        try {
            recorder.record(racingEventId, closureId, attemptId,
                    STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null);
            recorder.record(racingEventId, closureId, attemptId,
                    STUDENT_ID, COURSE_ID, "ACCOUNT_NOT_FOUND", null);
        } finally {
            reset(rejectionRepository);
        }

        assertThat(rejections.findAll()).hasSize(1);
    }

    @Test
    void technicalLifeHoldReleaseRecordsItAndDropsTheStaleHoldOfTheAttempt() {
        UUID attemptId = UUID.randomUUID();
        openAttemptWithLifeHold(attemptId, LIFE_HOLD_ID);
        UUID eventId = UUID.randomUUID();

        listener.onMessage(lifeHoldEnvelope(eventId, attemptId, LIFE_HOLD_ID, TECHNICAL_RELEASE));

        assertThat(lifeHoldReleases.findById(eventId)).hasValueSatisfying(release -> {
            assertThat(release.getAttemptId()).isEqualTo(attemptId);
            assertThat(release.getLifeHoldId()).isEqualTo(LIFE_HOLD_ID);
            assertThat(release.getReleaseReason()).isEqualTo(TECHNICAL_RELEASE);
            assertThat(release.getReleasedAt()).isNotNull();
            assertThat(release.getReceivedAt()).isNotNull();
        });
        assertThat(attempts.findById(attemptId)).hasValueSatisfying(attempt ->
                assertThat(attempt.getLifeHoldId()).isNull());
    }

    @Test
    void aReleaseOfAnotherReasonOrOfAnEarlierGenerationKeepsTheAttemptHold() {
        UUID attemptId = UUID.randomUUID();
        openAttemptWithLifeHold(attemptId, LIFE_HOLD_ID);
        String earlierGeneration = "0e5a2c77-31d4-4b90-9f11-77c1d0aa4e12";

        listener.onMessage(lifeHoldEnvelope(UUID.randomUUID(), attemptId, LIFE_HOLD_ID,
                "CHALLENGE_ABORTED"));
        listener.onMessage(lifeHoldEnvelope(UUID.randomUUID(), attemptId, earlierGeneration,
                TECHNICAL_RELEASE));

        assertThat(lifeHoldReleases.findAll()).hasSize(2);
        assertThat(attempts.findById(attemptId)).hasValueSatisfying(attempt ->
                assertThat(attempt.getLifeHoldId()).isEqualTo(LIFE_HOLD_ID));
    }

    @Test
    void lifeHoldReleaseAboutAnUnknownAttemptIsParkedWithoutPersisting() {
        assertThatThrownBy(() -> listener.onMessage(lifeHoldEnvelope(
                UUID.randomUUID(), UUID.randomUUID(), LIFE_HOLD_ID, TECHNICAL_RELEASE)))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        assertThat(lifeHoldReleases.findAll()).isEmpty();
    }

    @Test
    void duplicateLifeHoldRedeliveryIsIdempotent() {
        UUID attemptId = UUID.randomUUID();
        openAttemptWithLifeHold(attemptId, LIFE_HOLD_ID);
        UUID eventId = UUID.randomUUID();
        String envelope = lifeHoldEnvelope(eventId, attemptId, LIFE_HOLD_ID, TECHNICAL_RELEASE);

        listener.onMessage(envelope);
        listener.onMessage(envelope);

        assertThat(lifeHoldReleases.findAll()).hasSize(1);
        assertThat(attempts.findById(attemptId)).hasValueSatisfying(attempt ->
                assertThat(attempt.getLifeHoldId()).isNull());
    }

    // The audit row and the cleared hold are one transaction: a failure after the hold was
    // dropped must leave the attempt exactly as it was, and the retry must apply both.
    @Test
    void transientPersistenceFailureKeepsTheAuditRowAndTheAttemptHoldTogether() {
        UUID attemptId = UUID.randomUUID();
        openAttemptWithLifeHold(attemptId, LIFE_HOLD_ID);
        UUID eventId = UUID.randomUUID();
        String envelope = lifeHoldEnvelope(eventId, attemptId, LIFE_HOLD_ID, TECHNICAL_RELEASE);
        doThrow(new DataAccessResourceFailureException("connection reset"))
                .when(lifeHoldReleaseRepository).save(any(AttemptLifeHoldReleaseEntity.class));
        try {
            assertThatThrownBy(() -> listener.onMessage(envelope))
                    .isInstanceOf(DataAccessResourceFailureException.class);
            assertCommittedLifeHoldState(0, eventId, attemptId, LIFE_HOLD_ID);

            reset(lifeHoldReleaseRepository);
            listener.onMessage(envelope);
        } finally {
            reset(lifeHoldReleaseRepository);
        }

        assertCommittedLifeHoldState(1, eventId, attemptId, null);
    }

    private void assertCommittedLifeHoldState(long expectedReleases, UUID eventId, UUID attemptId,
            String expectedHoldId) {
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM attempt_life_hold_release WHERE event_id = ?", Long.class, eventId))
                .isEqualTo(expectedReleases);
        assertThat(jdbc.queryForObject("SELECT life_hold_id FROM attempt WHERE id = ?",
                String.class, attemptId)).isEqualTo(expectedHoldId);
    }

    // PostgreSQL keeps microseconds: compare against bounds a millisecond wider.
    private void assertResendScheduled(UUID closureId, LocalDateTime before, long delaySeconds) {
        LocalDateTime after = utcNow().plus(1, ChronoUnit.MILLIS);
        assertThat(outbox.findById(closureId)).hasValueSatisfying(closure -> {
            assertThat(closure.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
            assertThat(closure.getPublishAt()).isBetween(
                    before.truncatedTo(ChronoUnit.MILLIS).plusSeconds(delaySeconds), after.plusSeconds(delaySeconds));
        });
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    // The publisher sent the closure: the state an Accounting answer finds it in.
    private UUID publishedClosure(UUID attemptId, String eventType) {
        UUID closureId = closedAttempt(attemptId, eventType);
        markPublished(closureId);
        return closureId;
    }

    private void markPublished(UUID closureId) {
        jdbc.update("UPDATE outbox_event SET status = 'PUBLISHED', published_at = ?, publish_at = NULL WHERE id = ?",
                utcNow(), closureId);
    }

    private void assertRejection(AttemptLiquidationRejectionEntity rejection,
            UUID closureId, UUID attemptId, String reason, String invalidFields) {
        assertThat(rejection.getClosureEventId()).isEqualTo(closureId);
        assertThat(rejection.getAttemptId()).isEqualTo(attemptId);
        assertThat(rejection.getReason()).isEqualTo(reason);
        assertThat(rejection.getInvalidFields()).isEqualTo(invalidFields);
        assertThat(rejection.getReceivedAt()).isNotNull();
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
                .title("Rejection scenario")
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

    // An activated attempt that still carries its Accounting life hold, the state a technical
    // reservation release reaches.
    private UUID openAttemptWithLifeHold(UUID attemptId, String lifeHoldId) {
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
                .title("Life hold release scenario")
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
                .status(AttemptStatus.STARTED)
                .lifeHoldId(lifeHoldId)
                .authorizationRef("authorization-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .startedAt(BASE_TIME.minusHours(1))
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(1))
                .build());
        return attemptId;
    }

    // The envelope Accounting publishes on accounting.events for a released life hold: the attempt
    // travels as challenge_id and the payload carries no correlation id.
    private String lifeHoldEnvelope(UUID eventId, UUID attemptId, String lifeHoldId, String releaseReason) {
        String payload = "{\"challenge_id\":\"" + attemptId + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"life_hold_id\":\"" + lifeHoldId
                + "\",\"status\":\"RELEASED\",\"released_at\":\"2026-11-07T10:00:00Z\","
                + "\"release_reason\":\"" + releaseReason + "\"}";
        return "{\"event_id\":\"" + eventId + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIFE_HOLD_RELEASED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-11-07T10:00:00Z\",\"payload\":" + payload + "}";
    }

    private String rejectionEnvelope(UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, String reason, String invalidFields) {
        String payload = "{\"correlation_id\":\"" + correlationId + "\",\"student_id\":\"" + studentId
                + "\",\"course_id\":\"" + courseId + "\",\"attempt_id\":\"" + attemptId
                + "\",\"reason\":\"" + reason + "\""
                + (invalidFields == null ? "" : ",\"invalid_fields\":" + invalidFields) + "}";
        return "{\"event_id\":\"" + eventId + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_REJECTED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:20:03Z\",\"payload\":" + payload + "}";
    }

    private String unrelatedEnvelope() {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_SETTLED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:20:03Z\",\"payload\":{}}";
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AttemptClosureConfiguration.class, AccountingRejectionListener.class,
            EventOrganizationGuard.class, PracticalContentConsumerConfig.class})
    static class Services {
        @Bean
        Clock rejectionClock() {
            return Clock.systemUTC();
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}

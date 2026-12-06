package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeReconciler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReadAccess;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeLifeOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeOutcomeReconciliationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** Isolated PostgreSQL scenarios for life-outcome reconciliation against a fake Accounting transport. */
@SpringBootTest(classes = {AttemptLifeOutcomeReconciliationScenariosTest.Persistence.class,
        AttemptLifeOutcomeReconciliationScenariosTest.Services.class},
        properties = {"spring.kafka.listener.auto-startup=false",
                "app.accounting.life-outcome-reconciliation.enabled=true",
                "app.accounting.life-outcome-reconciliation.min-interval-seconds=0"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects",
        "PMD.ExcessiveImports", "PMD.TooManyFields", "PMD.GodClass"})
class AttemptLifeOutcomeReconciliationScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(AttemptLifeOutcomeReconciliationScenariosTest.class);
    static final AtomicReference<AccountingLifeOutcomeResponse> SNAPSHOT = new AtomicReference<>();
    static final AtomicInteger CALLS = new AtomicInteger();

    @Autowired AttemptLifeOutcomeQuery lifeOutcomes;
    @Autowired AttemptLifeOutcomeReconciler reconciler;
    @Autowired AttemptLifeOutcomeReconciliationRepository reconciliations;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AttemptGradeRevisionRepository gradeRevisions;
    @Autowired AttemptResultPropagationRepository propagations;
    @MockitoBean(name = "readCourseAccessClient") CourseAccessClient courseAccessClient;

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
        SNAPSHOT.set(null);
        CALLS.set(0);
        jdbc.execute("TRUNCATE attempt_life_outcome_reconciliation, attempt_result_propagation, "
                + "attempt_grade_revision, attempt_liquidation_confirmation, outbox_event, "
                + "attempt_result, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    void legacyInitialConfirmationIsReconciledOnceWithoutInventingConfirmedAt() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID accountingEvent = legacyConfirmation(closureId, attemptId);
        assertThat(query(attemptId).status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);

        SNAPSHOT.set(snapshot(attemptId, "SETTLED", 0, 1, accountingEvent, accountingEvent, -1, false));

        assertThat(reconciler.reconcile(attemptId)).isTrue();
        AttemptLifeOutcomeResponse confirmed = query(attemptId);
        assertThat(confirmed.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_LOSS);
        assertThat(confirmed.lifeDelta()).isEqualTo(-1);
        assertThat(confirmed.reason()).isEqualTo("LIFE_CONSUMED");
        assertThat(confirmed.resultRevision()).isEqualTo(1);
        assertThat(confirmed.confirmedAt()).isEqualTo(reconciliations.findAll().getFirst().getReconciledAt());

        assertThat(reconciler.reconcile(attemptId)).isFalse();
        assertThat(reconciliations.findAll()).hasSize(1);
        assertThat(confirmations.findAll().getFirst().getLifeDelta()).isNull();
    }

    @Test
    void insufficientOrInconsistentSnapshotsKeepThePendingOutcome() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID event = legacyConfirmation(closureId, attemptId);

        assertThat(reconciler.reconcile(attemptId)).isFalse();
        for (AccountingLifeOutcomeResponse bad : new AccountingLifeOutcomeResponse[] {
                snapshot(attemptId, "UNKNOWN", 0, 1, event, event, -1, false),
                snapshot(attemptId, "SETTLED", 0, 1, event, event, null, false),
                snapshot(attemptId, "SETTLED", 0, 1, UUID.randomUUID(), event, -1, false),
                snapshot(attemptId, "SETTLED", 0, 1, null, event, -1, false),
                snapshot(attemptId, "SETTLED", 0, 2, event, event, -1, false),
                snapshot(attemptId, "SETTLED", 1, 1, event, event, -1, false),
                snapshot(attemptId, "SETTLED", 0, 1, event, event, -1, true),
                snapshot(attemptId, "REVERSED", 0, 2, event, event, 0, true),
                snapshot(UUID.randomUUID(), "SETTLED", 0, 1, event, event, -1, false),
                withStudent(snapshot(attemptId, "SETTLED", 0, 1, event, event, -1, false), UUID.randomUUID())}) {
            SNAPSHOT.set(bad);
            assertThat(reconciler.reconcile(attemptId)).isFalse();
        }
        assertThat(reconciliations.findAll()).isEmpty();
        assertThat(query(attemptId).status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);
        assertThat(CALLS.get()).isPositive();
    }

    @Test
    void rectifiedRevisionNeedsItsExactAccountingEventAndAHigherVersion() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID initialEvent = legacyConfirmation(closureId, attemptId);
        UUID adjustedEvent = rectification(attemptId, closureId, 2);

        SNAPSHOT.set(snapshot(attemptId, "ADJUSTED", 2, 1, adjustedEvent, initialEvent, 0, false));
        assertThat(reconciler.reconcile(attemptId)).isFalse();
        SNAPSHOT.set(snapshot(attemptId, "ADJUSTED", 1, 2, adjustedEvent, initialEvent, 0, false));
        assertThat(reconciler.reconcile(attemptId)).isFalse();
        SNAPSHOT.set(snapshot(attemptId, "ADJUSTED", 2, 2, UUID.randomUUID(), initialEvent, 0, false));
        assertThat(reconciler.reconcile(attemptId)).isFalse();
        assertThat(query(attemptId).status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);

        SNAPSHOT.set(snapshot(attemptId, "ADJUSTED", 2, 2, adjustedEvent, initialEvent, 0, false));
        assertThat(reconciler.reconcile(attemptId)).isTrue();
        AttemptLifeOutcomeResponse confirmed = query(attemptId);
        assertThat(confirmed.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS);
        assertThat(confirmed.resultRevision()).isEqualTo(2);
        assertThat(confirmed.lifeDelta()).isZero();

        SNAPSHOT.set(snapshot(attemptId, "ADJUSTED", 2, 3, adjustedEvent, initialEvent, -1, false));
        assertThat(reconciler.reconcile(attemptId)).isTrue();
        assertThat(query(attemptId).lifeDelta()).isEqualTo(-1);
        SNAPSHOT.set(snapshot(attemptId, "ADJUSTED", 2, 2, adjustedEvent, initialEvent, 0, false));
        assertThat(reconciler.reconcile(attemptId)).isFalse();
        assertThat(query(attemptId).lifeDelta()).isEqualTo(-1);
        assertThat(reconciliations.findAll()).hasSize(2);
    }

    @Test
    void aSnapshotStoredForAnOlderRevisionNeverAnswersTheCurrentOne() {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId, "CHALLENGE_COMPLETED");
        UUID initialEvent = legacyConfirmation(closureId, attemptId);
        SNAPSHOT.set(snapshot(attemptId, "SETTLED", 0, 1, initialEvent, initialEvent, -1, false));
        assertThat(reconciler.reconcile(attemptId)).isTrue();

        rectification(attemptId, closureId, 2);

        AttemptLifeOutcomeResponse afterRectification = query(attemptId);
        assertThat(afterRectification.status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);
        assertThat(afterRectification.resultRevision()).isEqualTo(2);
    }

    private AttemptLifeOutcomeResponse query(UUID attemptId) {
        return lifeOutcomes.query(attemptId, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
    }

    private static AccountingLifeOutcomeResponse snapshot(UUID attemptId, String status, Integer revision,
            Integer version, UUID correlation, UUID initialCorrelation, Integer net, boolean reversed) {
        return new AccountingLifeOutcomeResponse(COURSE_ID, STUDENT_ID, attemptId, status, "COMPLETED",
                reversed, version, revision, correlation, initialCorrelation, -1, "LIFE_CONSUMED", net, net,
                "LIFE_CONSUMED");
    }

    private static AccountingLifeOutcomeResponse withStudent(AccountingLifeOutcomeResponse base, UUID student) {
        return new AccountingLifeOutcomeResponse(base.courseId(), student, base.attemptId(),
                base.settlementStatus(), base.closureType(), base.reversed(), base.outcomeVersion(),
                base.resultRevision(), base.correlationId(), base.initialCorrelationId(), base.initialLifeDelta(),
                base.initialLifeReason(), base.lastLifeDelta(), base.netLifeDelta(), base.lifeReason());
    }

    private UUID legacyConfirmation(UUID closureId, UUID attemptId) {
        UUID eventId = UUID.randomUUID();
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventId, closureId, attemptId, Instant.parse("2026-10-04T15:20:03Z")));
        return eventId;
    }

    private UUID rectification(UUID attemptId, UUID closureId, int revision) {
        UUID gradeRevisionId = UUID.randomUUID();
        gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder()
                .id(gradeRevisionId)
                .attemptId(attemptId)
                .source("PRACTICAL")
                .sourceRevision(revision)
                .sourceAuditId(UUID.randomUUID().toString())
                .previousQuality(new BigDecimal("40.00"))
                .quality(new BigDecimal("86.00"))
                .reason("Professor regrade")
                .performedByUserId(AUTHOR_ID.toString())
                .rectifiedAt(Instant.parse("2026-10-04T15:25:00Z"))
                .receivedAt(Instant.parse("2026-10-04T15:25:01Z"))
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build());
        UUID outcomeEvent = UUID.randomUUID();
        propagations.saveAndFlush(AttemptResultPropagationEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .gradeRevisionId(gradeRevisionId)
                .resultRevision(revision)
                .closureEventId(closureId)
                .eventType("CHALLENGE_RESULT_RECTIFIED")
                .payload("{}")
                .status(AttemptResultPropagationEntity.ADJUSTED)
                .createdAt(Instant.parse("2026-10-04T15:25:02Z"))
                .eventId(UUID.randomUUID())
                .outcomeEventId(outcomeEvent)
                .resolvedAt(Instant.parse("2026-10-04T15:26:00Z"))
                .build());
        return outcomeEvent;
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
                .title("Reconciliation scenario")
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

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AttemptLifeOutcomeQuery.class, AttemptLifeOutcomeReconciler.class, AttemptReadAccess.class})
    static class Services {
        @Bean
        Clock reconciliationClock() {
            return Clock.systemUTC();
        }

        @Bean
        ChallengeLifeOutcomeClient fakeAccounting() {
            return (organizationId, courseId, studentId, attemptId) -> {
                CALLS.incrementAndGet();
                return Optional.ofNullable(SNAPSHOT.get());
            };
        }
    }
}

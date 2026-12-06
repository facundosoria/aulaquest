package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** PostgreSQL scenarios for the facts the retry XP penalty counts: confirmed life losses and depletions. */
@SpringBootTest(classes = {XpPenaltyFactsScenariosTest.Persistence.class, XpPenaltyFactsScenariosTest.Services.class},
        properties = "spring.kafka.listener.auto-startup=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class XpPenaltyFactsScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(XpPenaltyFactsScenariosTest.class);

    @Autowired AccountingRejectionListener listener;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AttemptLifeDepletionRepository depletions;
    @MockitoBean CourseAccessClient courseAccessClient;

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
        jdbc.execute("UPDATE attempt SET depletion_id = NULL");
        jdbc.execute("TRUNCATE attempt_life_depletion, attempt_reversal, attempt_liquidation_confirmation, "
                + "attempt_liquidation_rejection, outbox_event, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    void onlyARequestedDebitConfirmedForItsClosureAndNotReversedIsALostLife() {
        UUID confirmed = failedAttempt(Boolean.TRUE);
        UUID pending = failedAttempt(Boolean.TRUE);
        UUID rejected = failedAttempt(Boolean.TRUE);
        UUID both = failedAttempt(Boolean.TRUE);
        UUID reversed = failedAttempt(Boolean.TRUE);
        UUID shielded = failedAttempt(Boolean.FALSE);
        UUID legacy = failedAttempt(null);
        UUID movedNothing = failedAttempt(Boolean.TRUE);
        UUID confirmedLoss = failedAttempt(Boolean.TRUE);
        listener.onMessage(liquidation("LIQUIDATION_APPLIED", confirmed, closureOf(confirmed)));
        listener.onMessage(liquidation("LIQUIDATION_REJECTED", rejected, closureOf(rejected)));
        listener.onMessage(liquidation("LIQUIDATION_APPLIED", both, closureOf(both)));
        listener.onMessage(liquidation("LIQUIDATION_REJECTED", both, closureOf(both)));
        listener.onMessage(liquidation("LIQUIDATION_APPLIED", reversed, closureOf(reversed)));
        jdbc.update("INSERT INTO attempt_reversal (event_id, closure_event_id, attempt_id, reason, requested_by, "
                + "requested_by_role, requested_at, status) VALUES (?, ?, ?, 'x', ?, 'PROFESSOR', NOW(), 'APPLIED')",
                UUID.randomUUID(), closureOf(reversed), reversed, AUTHOR_ID);
        listener.onMessage(liquidation("LIQUIDATION_APPLIED", shielded, closureOf(shielded)));
        listener.onMessage(liquidation("LIQUIDATION_APPLIED", legacy, closureOf(legacy)));
        // Accounting now confirms the real delta: zero means no life moved, a negative one is a loss.
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(),
                closureOf(movedNothing), movedNothing, Instant.now(), 0, "SHIELDED"));
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(),
                closureOf(confirmedLoss), confirmedLoss, Instant.now(), -1, "CHALLENGE_DEDUCT"));

        assertThat(confirmations.findConfirmedLifeLosses(List.of(confirmed, pending, rejected, both, reversed,
                shielded, legacy, movedNothing, confirmedLoss)))
                .containsExactlyInAnyOrder(confirmed, both, confirmedLoss);
    }

    @Test
    void aChallengeDebitToZeroLivesIsADepletionOnceAndAReversalUndoesIt() {
        UUID attemptId = failedAttempt(Boolean.TRUE);
        UUID eventId = UUID.randomUUID();
        String depleting = lifeDebited(eventId, attemptId, "CHALLENGE_DEDUCT", 0, "2026-10-04T15:00:00Z");

        listener.onMessage(depleting);
        listener.onMessage(depleting);
        listener.onMessage(lifeDebited(UUID.randomUUID(), attemptId, "CHALLENGE_DEDUCT", 2, "2026-10-04T15:01:00Z"));
        listener.onMessage(lifeDebited(UUID.randomUUID(), attemptId, "CHALLENGE_LOSS_ADJUSTMENT_DEBIT", 0,
                "2026-10-04T15:02:00Z"));

        assertThat(depletions.findAll()).singleElement().satisfies(depletion -> {
            assertThat(depletion.getEventId()).isEqualTo(eventId);
            assertThat(depletion.getAttemptId()).isEqualTo(attemptId);
            assertThat(depletion.isReversed()).isFalse();
        });

        listener.onMessage(lifeReversed(attemptId));

        assertThat(depletions.findById(eventId)).hasValueSatisfying(depletion ->
                assertThat(depletion.isReversed()).isTrue());
    }

    @Test
    void theLatestDepletionStillInForceIsTheOneARecoveryResolves() {
        UUID older = failedAttempt(Boolean.TRUE);
        UUID newer = failedAttempt(Boolean.TRUE);
        UUID reversedLatest = failedAttempt(Boolean.TRUE);
        UUID olderEvent = UUID.randomUUID();
        UUID newerEvent = UUID.randomUUID();
        listener.onMessage(lifeDebited(olderEvent, older, "CHALLENGE_DEDUCT", 0, "2026-10-04T10:00:00Z"));
        listener.onMessage(lifeDebited(newerEvent, newer, "CHALLENGE_DEDUCT", 0, "2026-10-04T11:00:00Z"));
        listener.onMessage(lifeDebited(UUID.randomUUID(), reversedLatest, "CHALLENGE_DEDUCT", 0,
                "2026-10-04T12:00:00Z"));
        listener.onMessage(lifeReversed(reversedLatest));

        assertThat(depletions.findFirstByOrganizationIdAndStudentIdAndCourseIdAndReversedFalseOrderByDebitedAtDescReceivedAtDesc(
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID))
                .hasValueSatisfying(depletion -> assertThat(depletion.getEventId()).isEqualTo(newerEvent));
    }

    private UUID closureOf(UUID attemptId) {
        return jdbc.queryForObject("SELECT id FROM outbox_event WHERE aggregate_id = ?", UUID.class, attemptId);
    }

    private UUID failedAttempt(Boolean lifeDebitRequested) {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).authorId(AUTHOR_ID).type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(AUTHOR_ID).createdAt(BASE_TIME.minusDays(1)).build());
        UUID versionId = versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title("Penalty facts")
                .difficulty(ChallengeDifficulty.MEDIUM).retries(0).approvalThreshold(60).mandatory(true)
                .createdBy(AUTHOR_ID).createdAt(BASE_TIME.minusDays(1)).build()).getId();
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).studentId(STUDENT_ID).challengeId(challengeId).challengeVersionId(versionId)
                .courseId(COURSE_ID).category(ChallengeCategory.NORMAL).attemptNumber(1).effectiveRetries(0)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.COMPLETED).lifeHoldId(attemptId.toString())
                .lifeDebitRequested(lifeDebitRequested)
                .startedAt(BASE_TIME.minusHours(2)).completedAt(BASE_TIME.minusHours(1))
                .createdBy(STUDENT_ID).createdAt(BASE_TIME.minusHours(2)).build());
        UUID closureId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(closureId).aggregateType("Attempt").aggregateId(attemptId).messageKey(STUDENT_ID.toString())
                .eventType("CHALLENGE_COMPLETED").payload("{}").status(OutboxEventStatus.PUBLISHED)
                .createdBy(STUDENT_ID).createdAt(BASE_TIME.minusHours(1)).attemptCount(0).build());
        return attemptId;
    }

    private static String liquidation(String type, UUID attemptId, UUID closureId) {
        String payload = "{\"correlation_id\":\"" + closureId + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + attemptId
                + "\",\"reason\":\"ATTEMPT_ALREADY_SETTLED\"}";
        return envelope(UUID.randomUUID(), type, "2026-10-04T15:20:03Z", payload);
    }

    private static String lifeDebited(UUID eventId, UUID attemptId, String movementType, int currentLives,
            String timestamp) {
        String payload = "{\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"quantity\":1,\"current_lives\":" + currentLives + ",\"movement_type\":\"" + movementType
                + "\",\"source_reference_id\":\"" + attemptId + "\",\"never_lost_a_life\":false}";
        return envelope(eventId, "LIFE_DEBITED", timestamp, payload);
    }

    private static String lifeReversed(UUID attemptId) {
        String payload = "{\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"quantity\":1,\"current_lives\":1,\"movement_type\":\"LIFE_REVERSAL\","
                + "\"source_reference_id\":\"" + attemptId + "\",\"never_lost_a_life\":true}";
        return envelope(UUID.randomUUID(), "LIFE_MOVEMENT_REVERSED", "2026-10-05T09:00:00Z", payload);
    }

    private static String envelope(UUID eventId, String type, String timestamp, String payload) {
        return "{\"event_id\":\"" + eventId + "\",\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION_ID
                + "\",\"producer\":\"tema-08-accounting-service\",\"event_type\":\"" + type
                + "\",\"event_version\":1,\"timestamp\":\"" + timestamp + "\",\"payload\":" + payload + "}";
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
        Clock penaltyFactsClock() {
            return Clock.systemUTC();
        }

        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}

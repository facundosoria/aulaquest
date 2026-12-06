package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.eq;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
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
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** Consumes a rejection through the registered listener on an isolated broker and group. */
@EmbeddedKafka(partitions = 1, topics = {AccountingRejectionKafkaIntegrationTest.TOPIC,
        AccountingRejectionKafkaIntegrationTest.DLT},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@SpringBootTest(classes = {AccountingRejectionKafkaIntegrationTest.Persistence.class,
        AccountingRejectionKafkaIntegrationTest.Services.class}, properties = {
    "app.kafka.topic.accounting-events=" + AccountingRejectionKafkaIntegrationTest.TOPIC,
    "app.kafka.consumer.accounting-group-id=accounting-rejection-kafka-test",
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "spring.jpa.show-sql=false",
    "spring.main.web-application-type=none",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate",
    "eureka.client.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountingRejectionKafkaIntegrationTest {
    static final String TOPIC = "accounting-rejection-test";
    static final String DLT = TOPIC + ".DLT";
    private static final BlockingQueue<ConsumerRecord<String, String>> DEAD_LETTERS = new LinkedBlockingQueue<>();
    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID REJECTION_ID = UUID.fromString("9b2f6c1e-3d4a-4f8b-a1c2-7e5d9f0b3a12");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AccountingRejectionKafkaIntegrationTest.class);

    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationRejectionRepository rejections;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @MockitoBean CourseAccessClient courseAccessClient;
    @MockitoSpyBean AccountingSettlementRecorder settlementRecorder;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @BeforeEach
    void cleanStateAndWaitForKafkaAssignment() throws Exception {
        jdbc.execute("TRUNCATE attempt_liquidation_confirmation, attempt_liquidation_rejection, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("accounting-rejection"), 1);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("accounting-rejection-dlt-observer"), 1);
        DEAD_LETTERS.clear();
    }

    @Test
    void consumesRejectionAndIgnoresUnrelatedEventsThroughTheIsolatedGroup() throws Exception {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId);
        String key = STUDENT_ID + ":" + COURSE_ID;

        kafkaTemplate.send(TOPIC, key, rejectionEnvelope(REJECTION_ID, closureId, attemptId)).get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(rejections.findById(REJECTION_ID)).hasValueSatisfying(rejection -> {
                    assertThat(rejection.getClosureEventId()).isEqualTo(closureId);
                    assertThat(rejection.getAttemptId()).isEqualTo(attemptId);
                    assertThat(rejection.getReason()).isEqualTo("LIFE_HOLD_NOT_FOUND");
                    assertThat(rejection.getInvalidFields()).isNull();
                    assertThat(rejection.getReceivedAt()).isNotNull();
                }));

        kafkaTemplate.send(TOPIC, key, unrelatedEnvelope()).get(5, TimeUnit.SECONDS);

        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(6)).untilAsserted(() ->
                assertThat(rejections.findAll()).hasSize(1));
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("100.00");
        assertThat(results.findByAttemptId(attemptId)).isPresent();
    }

    @Test
    void consumesConfirmationThroughTheIsolatedGroup() throws Exception {
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(attemptId);
        String key = STUDENT_ID + ":" + COURSE_ID;
        UUID confirmationId = UUID.randomUUID();

        kafkaTemplate.send(TOPIC, key, confirmationEnvelope(confirmationId, closureId, attemptId))
                .get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(confirmations.findById(confirmationId)).hasValueSatisfying(confirmation -> {
                    assertThat(confirmation.getClosureEventId()).isEqualTo(closureId);
                    assertThat(confirmation.getAttemptId()).isEqualTo(attemptId);
                    assertThat(confirmation.getReceivedAt()).isNotNull();
                }));
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
    }

    @Test
    void retriesAnAccountingEventWithoutOrganizationBeforeDeadLettering() throws Exception {
        String event = confirmationEnvelope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), false);
        kafkaTemplate.send(TOPIC, "missing-organization", event).get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(DEAD_LETTERS).hasSize(1));
        ConsumerRecord<String, String> parked = DEAD_LETTERS.poll();
        assertThat(parked).isNotNull();
        assertThat(parked.topic()).isEqualTo(DLT);
        assertThat(parked.value()).isEqualTo(event);
        assertThat(confirmations.findAll()).isEmpty();
    }

    @Test
    void permanentFailuresAreDurableAndDoNotBlockTheFollowingConfirmation() throws Exception {
        UUID attemptId = UUID.randomUUID();
        UUID closure = closedAttempt(attemptId);
        String malformed = "{broken-json";
        String unsupported = confirmationEnvelope(UUID.randomUUID(), closure, attemptId)
                .replace("\"event_version\":1", "\"event_version\":99");
        UUID brokenEvent = UUID.randomUUID();
        String persistent = confirmationEnvelope(brokenEvent, closure, attemptId);
        doThrow(new IllegalStateException("persistent unsupported state")).when(settlementRecorder)
                .record(eq(brokenEvent), eq(closure), eq(attemptId), eq(STUDENT_ID), eq(COURSE_ID));
        String valid = confirmationEnvelope(UUID.randomUUID(), closure, attemptId);
        for (String message : List.of(malformed, unsupported, persistent, valid)) {
            kafkaTemplate.send(TOPIC, STUDENT_ID.toString(), message).get(5, TimeUnit.SECONDS);
        }
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(DEAD_LETTERS).extracting(ConsumerRecord::value)
                    .containsExactlyInAnyOrder(malformed, unsupported, persistent);
            assertThat(confirmations.findByAttemptIdOrderByReceivedAtDesc(attemptId)).hasSize(1);
        });
        assertThat(DEAD_LETTERS).allSatisfy(record ->
                assertThat(record.headers().lastHeader("kafka_dlt-exception-message")).isNotNull());
    }

    private UUID closedAttempt(UUID attemptId) {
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
                .title("Kafka rejection")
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
                .eventType("CHALLENGE_COMPLETED")
                .payload("{\"eventId\":\"" + closureId + "\"}")
                .status(OutboxEventStatus.PENDING)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(1))
                .attemptCount(0)
                .build());
        return closureId;
    }

    private String rejectionEnvelope(UUID eventId, UUID correlationId, UUID attemptId) {
        return "{\"event_id\":\"" + eventId + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_REJECTED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:20:03Z\",\"payload\":{"
                + "\"correlation_id\":\"" + correlationId + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + attemptId
                + "\",\"reason\":\"LIFE_HOLD_NOT_FOUND\"}}";
    }

    private String confirmationEnvelope(UUID eventId, UUID correlationId, UUID attemptId) {
        return confirmationEnvelope(eventId, correlationId, attemptId, true);
    }

    private String confirmationEnvelope(UUID eventId, UUID correlationId, UUID attemptId,
            boolean includeOrganization) {
        String organization = includeOrganization
                ? "\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION_ID + "\","
                : "";
        return "{\"event_id\":\"" + eventId + "\"," + organization
                + "\"producer\":\"tema-08-accounting-service\","
                + "\"event_type\":\"LIQUIDATION_APPLIED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:20:03Z\",\"payload\":{"
                + "\"correlation_id\":\"" + correlationId + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + attemptId + "\"}}";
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
            PracticalContentConsumerConfig.class, EventOrganizationGuard.class,
            AccountingRejectionKafkaIntegrationTest.DeadLetterObserver.class})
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

    static class DeadLetterObserver {

        @KafkaListener(id = "accounting-rejection-dlt-observer", topics = DLT,
                groupId = "accounting-rejection-dlt-observer")
        void onMessage(ConsumerRecord<String, String> record) {
            DEAD_LETTERS.add(record);
        }
    }
}

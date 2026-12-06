package ar.edu.utn.frc.tup.p4.bootstrap;

import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiEvaluationService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import ar.edu.utn.frc.tup.p4.attempts.service.AiEvaluationStates;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;

/**
 * Runs one attempt through the complete engine and checks the closure event that reaches the topic.
 *
 * <p>The engine runs with its real composition, PostgreSQL and a Kafka broker. Roadmap, Accounting and the practical
 * service are replaced by in-process doubles. The test creates a published challenge, opens an attempt, delivers it
 * the way Tema 05 does (an {@code ATTEMPT_FINALIZED} event), submits the correction result, and then reads
 * {@code challenges.events}. The event must match the documented contract field by field, so renaming, dropping or
 * adding a field fails the test and names it.
 */
class FullCycleClosureEventTest {

    private static final String TOPIC = "challenges.events";
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID RESERVED_ITEM_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 12, 0);

    /** Envelope fields of {@code docs/contracts/eventos-bus.md}. */
    private static final List<String> ENVELOPE = List.of(
            "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id", "payload");
    /** Payload fields of {@code docs/contracts/eventos-bus.md}. */
    private static final List<String> PAYLOAD = List.of(
            "resources", "id_user", "id_course", "id_node", "id_attempt", "challenge_id", "challenge_version",
            "challenge_type", "content_type", "difficulty", "mandatory", "performed_by_user_id", "performed_by_role",
            "result");
    /** Resource fields of {@code docs/contracts/eventos-bus.md}. */
    private static final List<String> RESOURCES =
            List.of("coins", "xp", "add_live", "subtract_live", "active_item", "bonuses");
    /** Result fields of {@code docs/contracts/eventos-bus.md}. */
    private static final List<String> RESULT = List.of(
            "status", "score", "max_score", "completed_at", "late", "attempt_number", "resolution_time", "started_at",
            "submitted_at", "approval_threshold", "max_attempts", "last_attempt", "closure_reason", "closure_detail",
            "cause", "required_minimums_met");

    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(FullCycleClosureEventTest.class);

    @Test
    void anAttemptThatIsOpenedDeliveredAndCorrectedPublishesAClosureEventThatMatchesTheContract() {
        EmbeddedKafkaKraftBroker kafka = new EmbeddedKafkaKraftBroker(
                1, 1, TOPIC, "accounting.events");
        kafka.afterPropertiesSet();
        try (ConfigurableApplicationContext engine = startEngine(kafka.getBrokersAsString())) {
            UUID challengeId = UUID.randomUUID();
            createPublishedChallenge(engine, challengeId, ChallengeType.PRACTICAL);

            AttemptResponse opened = engine.getBean(AttemptOpeningService.class).start(
                    STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, challengeId, new AttemptStartRequest(COURSE_ID, NODE_ID, AttemptType.NORMAL));
            assertThat(opened.status()).isEqualTo(AttemptStatus.STARTED);
            assertThat(engine.getBean(AttemptRepository.class).findById(opened.attemptId()).orElseThrow().getNodeId())
                    .isEqualTo(NODE_ID);
            AttemptResponse resumed = engine.getBean(AttemptOpeningService.class).start(
                    STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, challengeId, new AttemptStartRequest(COURSE_ID, UUID.randomUUID(), AttemptType.NORMAL));
            assertThat(resumed.attemptId()).isEqualTo(opened.attemptId());

            engine.getBean(KafkaTemplate.class).send(TOPIC, opened.attemptId().toString(), finalized(opened.attemptId()));
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                    engine.getBean(AttemptRepository.class).findById(opened.attemptId()).orElseThrow().getStatus())
                    .isEqualTo(AttemptStatus.SUBMITTED));

            assertThat(engine.getBean(AttemptCompletionService.class).process(
                    opened.attemptId(), correction(opened.attemptId()))).isTrue();

            String event = awaitClosureEvent(kafka.getBrokersAsString(), opened.attemptId());
            assertMatchesTheContract(event, opened.attemptId(), challengeId);
        } finally {
            kafka.destroy();
        }
    }

    @Test
    void theoreticalClosureReachesKafkaWhileTheRecoveryWorkerIsWaitingForTema04() throws Exception {
        EmbeddedKafkaKraftBroker kafka = new EmbeddedKafkaKraftBroker(
                1, 1, TOPIC, "accounting.events");
        kafka.afterPropertiesSet();
        try (ConfigurableApplicationContext engine = startEngine(kafka.getBrokersAsString(), true)) {
            CountDownLatch recoveryStarted = new CountDownLatch(1);
            CountDownLatch releaseRecovery = new CountDownLatch(1);
            try {
                UUID challengeId = UUID.randomUUID();
                createPublishedChallenge(engine, challengeId, ChallengeType.THEORETICAL);
                AttemptResponse opened = engine.getBean(AttemptOpeningService.class).start(
                        STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, challengeId, new AttemptStartRequest(COURSE_ID, NODE_ID, AttemptType.NORMAL));
                assertThat(opened.status()).isEqualTo(AttemptStatus.STARTED);
                when(engine.getBean(TheoreticalAttemptFactReader.class).findSubmission(opened.attemptId()))
                        .thenAnswer(invocation -> {
                            recoveryStarted.countDown();
                            releaseRecovery.await();
                            return Optional.empty();
                        });
                assertThat(recoveryStarted.await(30, TimeUnit.SECONDS)).as("the real recovery worker is blocked").isTrue();

                String finalized = "{\"event_id\":\"" + UUID.randomUUID()
                        + "\",\"event_type\":\"ATTEMPT_FINALIZED\",\"event_version\":1,"
                        + "\"producer\":\"theoretical-challenge-service\",\"organization_id\":\""
                        + TestOrganizations.TEST_ORGANIZATION + "\",\"payload\":{\"attempt_id\":\""
                        + opened.attemptId() + "\",\"submitted_at\":\"" + Instant.now() + "\"}}";
                engine.getBean(KafkaTemplate.class).send(TOPIC, opened.attemptId().toString(), finalized);
                await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                        engine.getBean(AttemptRepository.class).findById(opened.attemptId()).orElseThrow().getStatus())
                        .isEqualTo(AttemptStatus.SUBMITTED));
                assertThat(engine.getBean(AttemptCompletionService.class).process(
                        opened.attemptId(), correction(opened.attemptId()))).isTrue();

                String event = awaitClosureEvent(kafka.getBrokersAsString(), opened.attemptId(), Duration.ofSeconds(15));
                assertThat(JsonPath.<String>read(event, "$.payload.content_type")).isEqualTo("THEORETICAL");
                assertThat(JsonPath.<String>read(event, "$.payload.id_node")).isEqualTo(NODE_ID.toString());
                assertThat(JsonPath.<Integer>read(event, "$.payload.result.max_score"))
                        .isEqualTo(200);
            } finally {
                releaseRecovery.countDown();
            }
        } finally {
            kafka.destroy();
        }
    }

    /**
     * Fires the technical correction and the terminal Tema 07 evaluation concurrently against
     * PostgreSQL and checks the attempt still closes exactly once.
     *
     * <p>The row lock serializes both paths, so only the arrival order varies: either the
     * correction applies the stored AI score, or it closes neutrally and the fact only registers.
     * Both orders must leave one terminal attempt, no pending wait, computed rewards, and a single
     * {@code CHALLENGE_COMPLETED} event.
     */
    @Test
    void concurrentCorrectionAndTerminalAiEvaluationCloseTheAttemptExactlyOnce() throws Exception {
        EmbeddedKafkaKraftBroker kafka = new EmbeddedKafkaKraftBroker(
                1, 1, TOPIC, "accounting.events");
        kafka.afterPropertiesSet();
        try (ConfigurableApplicationContext engine = startEngine(kafka.getBrokersAsString())) {
            UUID challengeId = UUID.randomUUID();
            createPublishedChallenge(engine, challengeId, ChallengeType.PRACTICAL);

            AttemptResponse opened = engine.getBean(AttemptOpeningService.class).start(
                    STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, challengeId, new AttemptStartRequest(COURSE_ID, NODE_ID, AttemptType.NORMAL));
            engine.getBean(KafkaTemplate.class).send(TOPIC, opened.attemptId().toString(), finalized(opened.attemptId()));
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                    engine.getBean(AttemptRepository.class).findById(opened.attemptId()).orElseThrow().getStatus())
                    .isEqualTo(AttemptStatus.SUBMITTED));

            AttemptCompletionService completion = engine.getBean(AttemptCompletionService.class);
            AttemptAiEvaluationService aiEvaluations = engine.getBean(AttemptAiEvaluationService.class);
            UUID attemptId = opened.attemptId();
            ResultadoCorreccionRequest correctionRequest = correction(attemptId);
            AiEvaluationRequest terminalAi = new AiEvaluationRequest(UUID.randomUUID(),
                    AiEvaluationStates.SCORE_CALCULATED, COURSE_ID, STUDENT_ID, 80, UUID.randomUUID(),
                    OffsetDateTime.now(ZoneOffset.UTC), null, null, null);

            ExecutorService race = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch go = new CountDownLatch(1);
                Future<Boolean> corrected = race.submit(() -> {
                    ready.countDown();
                    assertThat(go.await(30, TimeUnit.SECONDS)).as("race starts").isTrue();
                    return completion.process(attemptId, correctionRequest);
                });
                Future<AttemptAiEvaluationService.Outcome> evaluated = race.submit(() -> {
                    ready.countDown();
                    assertThat(go.await(30, TimeUnit.SECONDS)).as("race starts").isTrue();
                    return aiEvaluations.receive(attemptId, terminalAi);
                });
                assertThat(ready.await(30, TimeUnit.SECONDS)).as("both racers ready").isTrue();
                go.countDown();

                assertThat(corrected.get(60, TimeUnit.SECONDS)).as("correction accepted").isTrue();
                assertThat(evaluated.get(60, TimeUnit.SECONDS))
                        .isIn(AttemptAiEvaluationService.Outcome.STORED,
                                AttemptAiEvaluationService.Outcome.LATE_REGISTERED);

                await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                        engine.getBean(AttemptRepository.class).findById(attemptId).orElseThrow().getStatus())
                        .isEqualTo(AttemptStatus.COMPLETED));
                assertThat(engine.getBean(AttemptRepository.class).findById(attemptId).orElseThrow()
                        .getAiEvaluationPending()).isFalse();
                assertThat(countClosureEvents(kafka.getBrokersAsString(), attemptId, Duration.ofSeconds(10)))
                        .as("single CHALLENGE_COMPLETED event").isEqualTo(1);
            } finally {
                race.shutdownNow();
            }
        } finally {
            kafka.destroy();
        }
    }

    private void assertMatchesTheContract(String event, UUID attemptId, UUID challengeId) {
        assertThat(keys(event, "$")).as("envelope fields").containsExactlyInAnyOrderElementsOf(ENVELOPE);
        assertThat(keys(event, "$.payload")).as("payload fields").containsExactlyInAnyOrderElementsOf(PAYLOAD);
        assertThat(keys(event, "$.payload.resources")).as("payload.resources fields")
                .containsExactlyInAnyOrderElementsOf(RESOURCES);
        assertThat(keys(event, "$.payload.result")).as("payload.result fields")
                .containsExactlyInAnyOrderElementsOf(RESULT);

        assertThat(UUID.fromString(JsonPath.read(event, "$.event_id"))).isNotNull();
        assertThat(JsonPath.<String>read(event, "$.event_type")).isEqualTo("CHALLENGE_COMPLETED");
        assertThat(JsonPath.<Integer>read(event, "$.event_version")).isEqualTo(1);
        assertThat(Instant.parse(JsonPath.read(event, "$.timestamp"))).isNotNull();
        assertThat(JsonPath.<String>read(event, "$.producer")).isEqualTo("tema-03-challenges-service");

        assertThat(JsonPath.<String>read(event, "$.payload.id_user")).isEqualTo(STUDENT_ID.toString());
        assertThat(JsonPath.<String>read(event, "$.payload.id_course")).isEqualTo(COURSE_ID.toString());
        assertThat(JsonPath.<String>read(event, "$.payload.id_node")).isEqualTo(NODE_ID.toString());
        assertThat(JsonPath.<String>read(event, "$.payload.id_attempt")).isEqualTo(attemptId.toString());
        assertThat(JsonPath.<String>read(event, "$.payload.challenge_id")).isEqualTo(challengeId.toString());
        assertThat(JsonPath.<Integer>read(event, "$.payload.challenge_version")).isEqualTo(1);
        assertThat(JsonPath.<String>read(event, "$.payload.challenge_type")).isEqualTo("NORMAL");
        assertThat(JsonPath.<String>read(event, "$.payload.content_type")).isEqualTo("PRACTICAL");
        assertThat(JsonPath.<String>read(event, "$.payload.difficulty")).isEqualTo("MEDIUM");
        assertThat(JsonPath.<Boolean>read(event, "$.payload.mandatory")).isTrue();
        assertThat(JsonPath.<String>read(event, "$.payload.performed_by_user_id")).isEqualTo(STUDENT_ID.toString());
        assertThat(JsonPath.<String>read(event, "$.payload.performed_by_role")).isEqualTo("STUDENT");

        assertThat(JsonPath.<String>read(event, "$.payload.result.status")).isEqualTo("APPROVED");
        assertThat(JsonPath.<Number>read(event, "$.payload.result.score").doubleValue()).isEqualTo(172.0);
        assertThat(JsonPath.<Integer>read(event, "$.payload.result.max_score"))
                .as("max score of the pinned challenge version's scale").isEqualTo(200);
        assertThat(JsonPath.<Integer>read(event, "$.payload.result.attempt_number")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(event, "$.payload.result.approval_threshold")).isEqualTo(60);
        assertThat(JsonPath.<Integer>read(event, "$.payload.result.max_attempts")).isEqualTo(1);
        assertThat(JsonPath.<Boolean>read(event, "$.payload.result.last_attempt")).isTrue();
        assertThat(JsonPath.<Boolean>read(event, "$.payload.result.late")).isFalse();
        assertThat((Object) JsonPath.read(event, "$.payload.result.closure_reason")).isNull();
        assertThat(Instant.parse(JsonPath.read(event, "$.payload.result.completed_at"))).isNotNull();

        assertThat(JsonPath.<Boolean>read(event, "$.payload.resources.subtract_live")).isFalse();
        assertThat(JsonPath.<List<String>>read(event, "$.payload.resources.active_item"))
                .containsExactly(RESERVED_ITEM_ID.toString());
    }

    private static List<String> keys(String json, String path) {
        Map<String, Object> node = JsonPath.read(json, path);
        return List.copyOf(node.keySet());
    }

    private String awaitClosureEvent(String bootstrapServers, UUID attemptId) {
        return awaitClosureEvent(bootstrapServers, attemptId, Duration.ofSeconds(60));
    }

    private String awaitClosureEvent(String bootstrapServers, UUID attemptId, Duration timeout) {
        Properties config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "full-cycle-observer-" + UUID.randomUUID());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (isClosureOf(record.value(), attemptId)) {
                        return record.value();
                    }
                }
            }
        }
        throw new AssertionError("No CHALLENGE_COMPLETED event for attempt " + attemptId + " reached " + TOPIC);
    }

    private static boolean isClosureOf(String message, UUID attemptId) {
        try {
            return "CHALLENGE_COMPLETED".equals(JsonPath.read(message, "$.event_type"))
                    && attemptId.toString().equals(JsonPath.read(message, "$.payload.id_attempt"));
        } catch (RuntimeException notAnEngineEvent) {
            return false;
        }
    }

    private static int countClosureEvents(String bootstrapServers, UUID attemptId, Duration window) {
        Properties config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "full-cycle-counter-" + UUID.randomUUID());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        int closures = 0;
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.nanoTime() + window.toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (isClosureOf(record.value(), attemptId)) {
                        closures++;
                    }
                }
            }
        }
        return closures;
    }

    private static String finalized(UUID attemptId) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"ATTEMPT_FINALIZED\",\"event_version\":1,"
                + "\"producer\":\"practical-challenge-service\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION + "\",\"payload\":{\"attempt_id\":\"" + attemptId + "\"}}";
    }

    private static ResultadoCorreccionRequest correction(UUID attemptId) {
        return new ResultadoCorreccionRequest(new BigDecimal("86.00"), new BigDecimal("12.34"), attemptId.toString(),
                OffsetDateTime.now(ZoneOffset.UTC), new BigDecimal("999.99"), 999, "ignored-item-id");
    }

    private void createPublishedChallenge(ConfigurableApplicationContext engine, UUID challengeId, ChallengeType type) {
        engine.getBean(ChallengeRepository.class).saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId)
                .authorId(STUDENT_ID).type(type).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(STUDENT_ID).createdAt(CREATED_AT).build());
        engine.getBean(ChallengeVersionRepository.class).saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1).title("Full cycle")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(0).approvalThreshold(60)
                .maxScore(200)
                .createdBy(STUDENT_ID).createdAt(CREATED_AT).build());
        engine.getBean(PracticalContentReceiptRepository.class).saveAndFlush(
                new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));
    }

    private ConfigurableApplicationContext startEngine(String kafkaBootstrapServers) {
        return startEngine(kafkaBootstrapServers, false);
    }

    private ConfigurableApplicationContext startEngine(String kafkaBootstrapServers, boolean theoreticalRecovery) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.datasource.url", DATABASE.getJdbcUrl());
        properties.put("spring.datasource.username", DATABASE.getUsername());
        properties.put("spring.datasource.password", DATABASE.getPassword());
        properties.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
        properties.put("spring.jpa.database-platform", "org.hibernate.dialect.PostgreSQLDialect");
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        properties.put("spring.jpa.show-sql", "false");
        properties.put("spring.flyway.enabled", "true");
        properties.put("spring.kafka.bootstrap-servers", kafkaBootstrapServers);
        properties.put("spring.kafka.listener.auto-startup", "true");
        properties.put("spring.kafka.consumer.auto-offset-reset", "earliest");
        properties.put("app.kafka.consumer.practical-group-id", "full-cycle-" + UUID.randomUUID());
        properties.put("app.kafka.consumer.accounting-group-id", "full-cycle-" + UUID.randomUUID());
        properties.put("app.outbox.publisher-enabled", "true");
        properties.put("app.outbox.publish-interval-ms", "500");
        properties.put("app.correction.expiration-enabled", "false");
        properties.put("app.practical-challenge.reconciliation.enabled", "false");
        properties.put("app.theoretical-challenge.reconciliation.enabled", Boolean.toString(theoreticalRecovery));
        properties.put("app.theoretical-challenge.reconciliation.initial-delay-ms", "0");
        properties.put("app.theoretical-challenge.reconciliation.interval-ms", "100");
        properties.put("app.jwks-url", "http://127.0.0.1:1/.well-known/jwks.json");
        properties.put("app.jwks-refresh-ms", "3600000");
        properties.put("eureka.client.enabled", "false");
        properties.put("server.port", "0");
        return new SpringApplicationBuilder(EngineTestConfiguration.class, ExternalServiceDoubles.class)
                .profiles("prod")
                .web(WebApplicationType.SERVLET)
                .initializers(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("full-cycle-test-properties", properties)))
                .run();
    }

    @Configuration(proxyBeanMethods = false)
    static class ExternalServiceDoubles {
        @Bean
        @Primary
        CourseStreakSettingsClient courseStreakSettings() {
            return StreakTestSettings.disabledClient();
        }

        @Bean
        @Primary
        CourseAccessClient courseGitAccess() {
            CourseAccessClient client = mock(CourseAccessClient.class);
            when(client.hasGitOrganization(any(), any())).thenReturn(true);
            return client;
        }

        @Bean
        @Primary
        CourseParametersProvider coursesParameters() {
            CourseParametersProvider provider = mock(CourseParametersProvider.class);
            when(provider.forCourse(any(UUID.class), any())).thenReturn(new CourseParameters(
                    Map.of("easy", 100, "medium", 250, "hard", 500),
                    Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3, Map.of("mandatory", 100, "optional", 50),
                    Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1), 0L, null, null));
            return provider;
        }

        @Bean
        @Primary
        AttemptOpeningOperations openingOperations() {
            return new AttemptOpeningOperations() {
                @Override
                public AttemptEligibility checkEligibility(UUID studentId, UUID courseId, UUID nodeId) {
                    return new AttemptEligibility(true, null);
                }

                @Override
                public AttemptEligibility previewEligibility(UUID studentId, UUID courseId, UUID nodeId) {
                    return checkEligibility(studentId, courseId, nodeId);
                }

                @Override
                public AttemptAvailabilityWindow availabilityWindow(UUID courseId, UUID challengeId, UUID nodeId) {
                    return AttemptAvailabilityWindow.UNRESTRICTED;
                }

                @Override
                public void requireStudentGitEligibility(UUID studentId, UUID courseId, UUID challengeId,
                        UUID organizationId) {
                    // The simulated workspace student has a valid Git identity.
                }

                @Override
                public boolean theoreticalContentExists(UUID challengeId, UUID organizationId) {
                    return false;
                }

                @Override
                public ReservationOutcome reserve(AttemptProvisioningContext context) {
                    String hold = context.lifeAtStake() ? UUID.randomUUID().toString() : null;
                    // A coin potion, not a shield: an approved attempt must still list it in
                    // active_item so Accounting spends one use (issue #454).
                    return new ReservationOutcome(hold, List.of(sampleReservation(RESERVED_ITEM_ID, "BOOST_COINS")));
                }

                @Override
                public void provision(AttemptProvisioningContext context) {
                    // The practical service is simulated: nothing to provision.
                }

                @Override
                public PracticalWorkspaceStatus provisionPracticalAsync(AttemptProvisioningContext context) {
                    return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null);
                }

                @Override
                public PracticalWorkspaceStatus practicalProvisioningStatus(AttemptProvisioningContext context) {
                    return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null);
                }
            };
        }

        @Bean
        @Primary
        TheoreticalAttemptFactReader theoreticalFacts() {
            return mock(TheoreticalAttemptFactReader.class);
        }

        @Bean
        @Primary
        PracticalAttemptFactReader practicalFacts() {
            return new PracticalAttemptFactReader() {
                @Override
                public Instant submittedAt(UUID attemptId) {
                    return Instant.now();
                }

                @Override
                public Optional<Instant> findSubmission(UUID attemptId) {
                    return Optional.empty();
                }

                @Override
                public Optional<CorrectionFact> findCorrection(UUID attemptId) {
                    return Optional.empty();
                }
            };
        }
    }
}

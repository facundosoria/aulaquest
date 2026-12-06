package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.OutboxPublisherService;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * US-02 T6: once the retry budget is exhausted the Outbox row is forwarded to the Dead Letter
 * Topic and marked DEAD_LETTER. The broker is up but the main topic does not exist and topic
 * auto-creation is disabled, so every send to it fails while the DLT stays reachable. Runs
 * against a real PostgreSQL with the Flyway migrations.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
class OutboxDeadLetterIntegrationTest {

    /** Main topic, deliberately never created on the broker. */
    private static final String MISSING_TOPIC = "administration.events";

    /** Dead Letter Topic of the publisher, the only topic that exists. */
    private static final String DLT_TOPIC = "administration.events.DLT";

    /** Attempts, including the first one, before the row is sent to the DLT. */
    private static final int MAX_RETRIES = 3;

    /** Base delay of the exponential backoff, in ms. */
    private static final long BACKOFF_BASE_MS = 200L;

    /** Cap of the exponential backoff, in ms. */
    private static final long BACKOFF_MAX_MS = 800L;

    /** Maximum wait of the producer for the metadata of a topic, in ms. */
    private static final String MAX_BLOCK_MS = "2000";

    /** Scheduler delay long enough to keep it idle: the test drives every cycle. */
    private static final String SCHEDULER_IDLE_MS = "3600000";

    /** Maximum wait while polling the broker, in milliseconds. */
    private static final long POLL_TIMEOUT_MS = 20000L;

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Real Kafka broker that refuses to create topics on demand. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"))
                    .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    @Autowired
    private OutboxPublisherService outboxPublisherService;

    @Autowired
    private OutboxMessageRepository outboxMessageRepository;

    /**
     * Points the context at the containers, runs the real migrations and shortens the budget.
     *
     * @param registry the registry of dynamic test properties.
     */
    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.producer.properties.max.block.ms", () -> MAX_BLOCK_MS);
        registry.add("outbox.publisher.topic", () -> MISSING_TOPIC);
        registry.add("outbox.publisher.dlt-topic", () -> DLT_TOPIC);
        registry.add("outbox.publisher.send-timeout-ms", () -> "10000");
        registry.add("outbox.publisher.max-retries", () -> String.valueOf(MAX_RETRIES));
        registry.add("outbox.publisher.backoff-base-ms", () -> String.valueOf(BACKOFF_BASE_MS));
        registry.add("outbox.publisher.backoff-max-ms", () -> String.valueOf(BACKOFF_MAX_MS));
        registry.add("outbox.publisher.initial-delay-ms", () -> SCHEDULER_IDLE_MS);
        registry.add("outbox.publisher.fixed-delay-ms", () -> SCHEDULER_IDLE_MS);
    }

    /**
     * Creates only the DLT: the main topic must stay unavailable for the whole test.
     *
     * @throws ExecutionException if the broker rejects the creation.
     * @throws InterruptedException if the creation is interrupted.
     */
    @BeforeAll
    static void createDeadLetterTopic() throws ExecutionException, InterruptedException {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(DLT_TOPIC, 1, (short) 1))).all().get();
        }
    }

    @BeforeEach
    void cleanOutbox() {
        outboxMessageRepository.deleteAll();
    }

    @Test
    @DisplayName("Retries with backoff until the budget is exhausted, then forwards to the DLT and marks DEAD_LETTER")
    void publishPendingMessages_topicUnavailableUntilBudgetExhausted_forwardsToDltAndMarksDeadLetter() {
        // GIVEN
        String paramKey = uniqueKey();
        String payload = envelope("evt-dlt", paramKey);
        OutboxMessage pending = outboxMessageRepository.save(outboxRow(paramKey, payload));

        for (int attempt = 1; attempt < MAX_RETRIES; attempt++) {
            // WHEN
            outboxPublisherService.publishPendingMessages();

            // THEN the row is retried while the budget lasts
            OutboxMessage retried = outboxMessageRepository.findById(pending.getId()).orElseThrow();
            assertEquals(OutboxStatus.PENDING, retried.getStatus(), "Within the budget the row stays PENDING");
            assertEquals(attempt, retried.getRetryCount());
            assertNotNull(retried.getNextAttemptAt(), "Each retry must be scheduled with a backoff");
            assertNull(retried.getPublishedAt());
            waitUntil(retried.getNextAttemptAt());
        }

        // WHEN the last attempt fails too
        outboxPublisherService.publishPendingMessages();

        // THEN
        OutboxMessage deadLetter = outboxMessageRepository.findById(pending.getId()).orElseThrow();
        assertEquals(OutboxStatus.DEAD_LETTER, deadLetter.getStatus());
        assertEquals(MAX_RETRIES - 1, deadLetter.getRetryCount(), "The DLT forward does not add a retry");
        assertNotNull(deadLetter.getPublishedAt(), "The DLT acknowledgement instant must be stored");

        List<ConsumerRecord<String, String>> dltRecords = consumeByKey(paramKey, 1);
        assertEquals(1, dltRecords.size(), "Exactly one copy must reach the DLT");
        assertEquals(paramKey, dltRecords.get(0).key(), "The DLT keeps the param_key as Message Key");
        assertEquals(payload, dltRecords.get(0).value(), "The payload must reach the DLT intact");
    }

    @Test
    @DisplayName("A DEAD_LETTER row is never picked again by the publisher")
    void publishPendingMessages_withDeadLetterRow_doesNotPublishItAgain() {
        // GIVEN
        String paramKey = uniqueKey();
        OutboxMessage deadLetter = outboxRow(paramKey, envelope("evt-already-dead", paramKey));
        deadLetter.setStatus(OutboxStatus.DEAD_LETTER);
        deadLetter.setRetryCount(MAX_RETRIES - 1);
        OutboxMessage stored = outboxMessageRepository.save(deadLetter);

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        OutboxMessage untouched = outboxMessageRepository.findById(stored.getId()).orElseThrow();
        assertEquals(OutboxStatus.DEAD_LETTER, untouched.getStatus());
        assertEquals(MAX_RETRIES - 1, untouched.getRetryCount(), "A DEAD_LETTER row must not be retried");
        assertEquals(0, consumeByKey(paramKey, 1).size(), "A DEAD_LETTER row must not be forwarded again");
    }

    private void waitUntil(OffsetDateTime instant) {
        await().atMost(Duration.ofMillis(BACKOFF_MAX_MS * 5)).pollInterval(Duration.ofMillis(50))
                .until(() -> !OffsetDateTime.now(ZoneOffset.UTC).isBefore(instant));
    }

    private String uniqueKey() {
        return "PAR-" + UUID.randomUUID();
    }

    private String envelope(String eventId, String paramKey) {
        return "{\"event_id\":\"" + eventId
                + "\",\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\""
                + ",\"event_version\":1"
                + ",\"timestamp\":\"2026-09-22T14:30:00Z\""
                + ",\"producer\":\"tema-12-backoffice-service\""
                + ",\"payload\":{\"param_key\":\"" + paramKey + "\"}}";
    }

    private OutboxMessage outboxRow(String paramKey, String payload) {
        OutboxMessage row = new OutboxMessage();
        row.setAggregateType("GlobalParameter");
        row.setAggregateId(paramKey);
        row.setParamKey(paramKey);
        row.setEventType("GLOBAL_CONFIGURATION_CHANGED");
        row.setPayload(payload);
        row.setStatus(OutboxStatus.PENDING);
        row.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return row;
    }

    private List<ConsumerRecord<String, String>> consumeByKey(String key, int expected) {
        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            consumer.subscribe(List.of(DLT_TOPIC));
            long deadline = System.currentTimeMillis() + POLL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline && collected.size() < expected) {
                ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : polled) {
                    if (key.equals(record.key())) {
                        collected.add(record);
                    }
                }
            }
        }
        return collected;
    }

    private KafkaConsumer<String, String> newConsumer() {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "t6-dlt-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(properties);
    }
}

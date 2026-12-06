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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 06B-T2: Integration test for strict partition key ordering with Testcontainers and Kafka.
 * Verifies that when version 1 (v1) fails to publish or is in backoff, version 2 (v2) of the
 * same partition key is NOT dispatched ahead of v1, while messages belonging to other partition
 * keys continue publishing in parallel. Once v1 is resolved or dead-lettered, v2 is unblocked.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
class OutboxKeyOrderIntegrationTest {

    /** Valid destination topic created on the broker. */
    private static final String TOPIC = "administration.events";

    /** Topic deliberately never created on the broker to trigger publication failure. */
    private static final String MISSING_TOPIC = "missing.failing.topic";

    /** Dead Letter Topic of the publisher. */
    private static final String DLT_TOPIC = "administration.events.DLT";

    /** Attempts before the row is moved to the DLT. */
    private static final int MAX_RETRIES = 3;

    /** Base delay of the exponential backoff, in ms. */
    private static final long BACKOFF_BASE_MS = 200L;

    /** Cap of the exponential backoff, in ms. */
    private static final long BACKOFF_MAX_MS = 800L;

    /** Maximum wait of the producer for metadata of a topic, in ms. */
    private static final String MAX_BLOCK_MS = "2000";

    /** Scheduler delay long enough to keep it idle during test execution. */
    private static final String SCHEDULER_IDLE_MS = "3600000";

    /** Maximum wait while polling Kafka, in ms. */
    private static final long POLL_TIMEOUT_MS = 10000L;

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Real Kafka broker with auto topic creation disabled. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"))
                    .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    @Autowired
    private OutboxPublisherService outboxPublisherService;

    @Autowired
    private OutboxMessageRepository outboxMessageRepository;

    /**
     * Registers dynamic container properties for database and Kafka.
     *
     * @param registry the property registry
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
        registry.add("outbox.publisher.topic", () -> TOPIC);
        registry.add("outbox.publisher.dlt-topic", () -> DLT_TOPIC);
        registry.add("outbox.publisher.batch-size", () -> "20");
        registry.add("outbox.publisher.send-timeout-ms", () -> "5000");
        registry.add("outbox.publisher.max-retries", () -> String.valueOf(MAX_RETRIES));
        registry.add("outbox.publisher.backoff-base-ms", () -> String.valueOf(BACKOFF_BASE_MS));
        registry.add("outbox.publisher.backoff-max-ms", () -> String.valueOf(BACKOFF_MAX_MS));
        registry.add("outbox.publisher.initial-delay-ms", () -> SCHEDULER_IDLE_MS);
        registry.add("outbox.publisher.fixed-delay-ms", () -> SCHEDULER_IDLE_MS);
    }

    /**
     * Creates the valid destination topics on Kafka before tests run.
     *
     * @throws ExecutionException if topic creation fails
     * @throws InterruptedException if topic creation is interrupted
     */
    @BeforeAll
    static void createTopics() throws ExecutionException, InterruptedException {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(TOPIC, 2, (short) 1),
                    new NewTopic(DLT_TOPIC, 1, (short) 1)
            )).all().get();
        }
    }

    @BeforeEach
    void cleanOutbox() {
        outboxMessageRepository.deleteAll();
    }

    @Test
    @DisplayName("When v1 fails to publish, v2 of the same key is skipped while other keys publish")
    void publishPendingMessages_v1FailsInBatch_skipsV2OfSameKeyAndPublishesOtherKey() {
        // GIVEN
        String keyA = uniqueKey();
        String keyB = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // v1 of Key A targets a missing topic -> will fail
        OutboxMessage v1 = outboxRow(keyA, envelope("evt-a-v1", keyA, 1), OutboxStatus.PENDING, now.minusSeconds(10));
        v1.setTopic(MISSING_TOPIC);
        v1 = outboxMessageRepository.save(v1);

        // v2 of Key A targets the valid topic -> would succeed if attempted, but must NOT be sent
        OutboxMessage v2 = outboxRow(keyA, envelope("evt-a-v2", keyA, 2), OutboxStatus.PENDING, now.minusSeconds(5));
        v2.setTopic(TOPIC);
        v2 = outboxMessageRepository.save(v2);

        // Message of Key B targets the valid topic -> must succeed in parallel
        OutboxMessage otherKey = outboxRow(keyB, envelope("evt-b-v1", keyB, 1), OutboxStatus.PENDING, now.minusSeconds(2));
        otherKey.setTopic(TOPIC);
        otherKey = outboxMessageRepository.save(otherKey);

        // WHEN: publisher cycle runs
        outboxPublisherService.publishPendingMessages();

        // THEN: in database
        OutboxMessage storedV1 = outboxMessageRepository.findById(v1.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, storedV1.getStatus(), "v1 remains PENDING after failure");
        assertEquals(1, storedV1.getRetryCount(), "v1 increments retry count");
        assertNotNull(storedV1.getNextAttemptAt(), "v1 is placed into backoff");

        OutboxMessage storedV2 = outboxMessageRepository.findById(v2.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, storedV2.getStatus(), "v2 must remain untouched PENDING");
        assertEquals(0, storedV2.getRetryCount(), "v2 must not have been attempted");

        OutboxMessage storedOther = outboxMessageRepository.findById(otherKey.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, storedOther.getStatus(), "other key must be PUBLISHED");

        // THEN: in Kafka broker
        List<ConsumerRecord<String, String>> keyARecords = consumeByKey(TOPIC, keyA, 1, Duration.ofSeconds(1));
        assertTrue(keyARecords.isEmpty(), "v2 must NEVER be published to Kafka before v1");

        List<ConsumerRecord<String, String>> keyBRecords = consumeByKey(TOPIC, keyB, 1);
        assertEquals(1, keyBRecords.size(), "Key B record must be received on Kafka");
        assertEquals(keyB, keyBRecords.get(0).key(), "Key B record key must match");
    }

    @Test
    @DisplayName("When older row is in backoff, newer row of same key is not queried while other keys publish")
    void publishPendingMessages_olderRowInBackoff_blocksNewerRowFromReadyQuery() {
        // GIVEN
        String keyA = uniqueKey();
        String keyB = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // v1 of Key A is in backoff until 1 hour from now
        OutboxMessage v1 = outboxRow(keyA, envelope("evt-a-v1", keyA, 1), OutboxStatus.PENDING, now.minusSeconds(10));
        v1.setTopic(TOPIC);
        v1.setRetryCount(1);
        v1.setNextAttemptAt(now.plusHours(1));
        v1 = outboxMessageRepository.save(v1);

        // v2 of Key A is ready, but created after v1
        OutboxMessage v2 = outboxRow(keyA, envelope("evt-a-v2", keyA, 2), OutboxStatus.PENDING, now.minusSeconds(5));
        v2.setTopic(TOPIC);
        v2 = outboxMessageRepository.save(v2);

        // Other key is ready
        OutboxMessage otherKey = outboxRow(keyB, envelope("evt-b-v1", keyB, 1), OutboxStatus.PENDING, now.minusSeconds(2));
        otherKey.setTopic(TOPIC);
        otherKey = outboxMessageRepository.save(otherKey);

        // WHEN: publisher cycle runs
        outboxPublisherService.publishPendingMessages();

        // THEN: v2 was NOT touched
        OutboxMessage storedV2 = outboxMessageRepository.findById(v2.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, storedV2.getStatus(), "v2 must remain PENDING while v1 is in backoff");
        assertEquals(0, storedV2.getRetryCount(), "v2 retry count must remain 0");

        // Other key is published
        OutboxMessage storedOther = outboxMessageRepository.findById(otherKey.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, storedOther.getStatus(), "other key must be PUBLISHED independently");

        // In Kafka: v2 never arrived
        List<ConsumerRecord<String, String>> keyARecords = consumeByKey(TOPIC, keyA, 1, Duration.ofSeconds(1));
        assertTrue(keyARecords.isEmpty(), "v2 must not have been published while v1 is in backoff");
    }

    @Test
    @DisplayName("When both v1 and v2 succeed, they are published in strict chronological order with same partition")
    void publishPendingMessages_bothValidRows_publishesStrictlyInOrder() {
        // GIVEN
        String keyA = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        OutboxMessage v1 = outboxRow(keyA, envelope("evt-ord-v1", keyA, 1), OutboxStatus.PENDING, now.minusSeconds(10));
        v1.setTopic(TOPIC);
        v1 = outboxMessageRepository.save(v1);

        OutboxMessage v2 = outboxRow(keyA, envelope("evt-ord-v2", keyA, 2), OutboxStatus.PENDING, now.minusSeconds(5));
        v2.setTopic(TOPIC);
        v2 = outboxMessageRepository.save(v2);

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN: both in database are PUBLISHED
        OutboxMessage storedV1 = outboxMessageRepository.findById(v1.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, storedV1.getStatus(), "v1 must be marked as PUBLISHED");

        OutboxMessage storedV2 = outboxMessageRepository.findById(v2.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, storedV2.getStatus(), "v2 must be marked as PUBLISHED");

        List<ConsumerRecord<String, String>> records = consumeByKey(TOPIC, keyA, 2);
        assertEquals(2, records.size(), "Both records must arrive at Kafka");
        assertEquals(records.get(0).partition(), records.get(1).partition(), "Must share the same partition");
        assertTrue(records.get(0).value().contains("evt-ord-v1"), "v1 must be first");
        assertTrue(records.get(1).value().contains("evt-ord-v2"), "v2 must be second");
        assertTrue(records.get(0).offset() < records.get(1).offset(), "v1 offset must be lower than v2 offset");
    }

    @Test
    @DisplayName("When older row is moved to DEAD_LETTER, newer row of same key is unblocked")
    void publishPendingMessages_olderRowDeadLettered_unblocksNewerRow() {
        // GIVEN
        String keyA = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // v1 is DEAD_LETTER
        OutboxMessage v1 = outboxRow(keyA, envelope("evt-dl-v1", keyA, 1), OutboxStatus.DEAD_LETTER, now.minusSeconds(10));
        v1.setTopic(TOPIC);
        v1.setRetryCount(MAX_RETRIES);
        v1 = outboxMessageRepository.save(v1);

        // v2 is PENDING
        OutboxMessage v2 = outboxRow(keyA, envelope("evt-dl-v2", keyA, 2), OutboxStatus.PENDING, now.minusSeconds(5));
        v2.setTopic(TOPIC);
        v2 = outboxMessageRepository.save(v2);

        // WHEN: publisher runs
        outboxPublisherService.publishPendingMessages();

        // THEN: v2 is unblocked and PUBLISHED
        OutboxMessage storedV2 = outboxMessageRepository.findById(v2.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, storedV2.getStatus(), "v2 must be published now");

        List<ConsumerRecord<String, String>> records = consumeByKey(TOPIC, keyA, 1);
        assertEquals(1, records.size(), "v2 must be received on Kafka");
        assertTrue(records.get(0).value().contains("evt-dl-v2"), "unblocked record payload must correspond to v2");
    }

    private String uniqueKey() {
        return "PAR-" + UUID.randomUUID();
    }

    private String envelope(String eventId, String paramKey, int eventVersion) {
        return "{\"event_id\":\"" + eventId
                + "\",\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\""
                + ",\"event_version\":" + eventVersion
                + ",\"timestamp\":\"2026-10-01T12:00:00Z\""
                + ",\"producer\":\"tema-12-backoffice-service\""
                + ",\"payload\":{\"param_key\":\"" + paramKey + "\"}}";
    }

    private OutboxMessage outboxRow(String paramKey, String payload,
                                    OutboxStatus status, OffsetDateTime createdAt) {
        OutboxMessage row = new OutboxMessage();
        row.setAggregateType("GlobalParameter");
        row.setAggregateId(paramKey);
        row.setParamKey(paramKey);
        row.setEventType("GLOBAL_CONFIGURATION_CHANGED");
        row.setPayload(payload);
        row.setStatus(status);
        row.setCreatedAt(createdAt);
        return row;
    }

    /**
     * Consumes records from Kafka matching a specific key until the expected count is reached
     * or the default poll timeout expires.
     *
     * @param topic the topic to consume from
     * @param key the expected partition key
     * @param expected the number of records to wait for
     * @return the list of collected records
     */
    private List<ConsumerRecord<String, String>> consumeByKey(String topic, String key, int expected) {
        return consumeByKey(topic, key, expected, Duration.ofMillis(POLL_TIMEOUT_MS));
    }

    /**
     * Consumes records from Kafka matching a specific key until the expected count is reached
     * or the specified timeout expires.
     *
     * @param topic the topic to consume from
     * @param key the expected partition key
     * @param expected the number of records to wait for
     * @param timeout the maximum duration to wait for messages
     * @return the list of collected records
     */
    private List<ConsumerRecord<String, String>> consumeByKey(String topic, String key, int expected, Duration timeout) {
        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline && collected.size() < expected) {
                ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(200));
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
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "it-order-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(properties);
    }
}

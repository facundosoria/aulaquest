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
import org.junit.jupiter.api.AfterEach;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * US-02 T6: resilience of the Outbox publisher when the Kafka broker goes down (CA2, BDD scenario 2).
 * The broker container is paused to simulate the outage and resumed to simulate its recovery;
 * pausing keeps the mapped port, so the producer reconnects to the same address. Runs against a
 * real PostgreSQL with the Flyway migrations, so retry_count and next_attempt_at come from V3.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
class OutboxBrokerOutageIntegrationTest {

    /** Destination topic of the administration domain events. */
    private static final String TOPIC = "administration.events";

    /** Dead Letter Topic of the publisher. */
    private static final String DLT_TOPIC = "administration.events.DLT";

    /** Attempts before the DLT, high enough to keep the retries on the main topic. */
    private static final int MAX_RETRIES = 10;

    /** Base delay of the exponential backoff, in ms. */
    private static final long BACKOFF_BASE_MS = 1000L;

    /** Cap of the exponential backoff, in ms. */
    private static final long BACKOFF_MAX_MS = 4000L;

    /** Maximum wait of the producer for metadata or buffer space, in ms. */
    private static final String MAX_BLOCK_MS = "2000";

    /** Maximum wait of the producer for a single broker response, in ms. */
    private static final String REQUEST_TIMEOUT_MS = "1000";

    /**
     * Lifetime of a record inside the producer, shorter than the publisher acknowledgement wait:
     * a send against the paused broker fails fast and the record expires instead of lingering.
     */
    private static final String DELIVERY_TIMEOUT_MS = "1500";

    /** Acknowledgement wait of the publisher, in ms. */
    private static final String SEND_TIMEOUT_MS = "5000";

    /** Scheduler delay long enough to keep it idle: the test drives every cycle. */
    private static final String SCHEDULER_IDLE_MS = "3600000";

    /** Tolerance for the database timestamp precision, in ms. */
    private static final long CLOCK_TOLERANCE_MS = 5L;

    /** Maximum wait while polling the broker, in milliseconds. */
    private static final long POLL_TIMEOUT_MS = 20000L;

    /** Maximum wait for the publisher to recover once the broker is back. */
    private static final Duration RECOVERY_TIMEOUT = Duration.ofSeconds(60);

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Real Kafka broker, same image as the project compose. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"));

    @Autowired
    private OutboxPublisherService outboxPublisherService;

    @Autowired
    private OutboxMessageRepository outboxMessageRepository;

    /**
     * Points the context at the containers, runs the real migrations and shortens the timeouts.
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
        registry.add("spring.kafka.producer.properties.request.timeout.ms", () -> REQUEST_TIMEOUT_MS);
        registry.add("spring.kafka.producer.properties.delivery.timeout.ms", () -> DELIVERY_TIMEOUT_MS);
        registry.add("outbox.publisher.topic", () -> TOPIC);
        registry.add("outbox.publisher.dlt-topic", () -> DLT_TOPIC);
        registry.add("outbox.publisher.send-timeout-ms", () -> SEND_TIMEOUT_MS);
        registry.add("outbox.publisher.max-retries", () -> String.valueOf(MAX_RETRIES));
        registry.add("outbox.publisher.backoff-base-ms", () -> String.valueOf(BACKOFF_BASE_MS));
        registry.add("outbox.publisher.backoff-max-ms", () -> String.valueOf(BACKOFF_MAX_MS));
        registry.add("outbox.publisher.initial-delay-ms", () -> SCHEDULER_IDLE_MS);
        registry.add("outbox.publisher.fixed-delay-ms", () -> SCHEDULER_IDLE_MS);
    }

    /**
     * Creates the topics up front so the first send does not race the topic auto-creation.
     *
     * @throws ExecutionException if the broker rejects the creation.
     * @throws InterruptedException if the creation is interrupted.
     */
    @BeforeAll
    static void createTopics() throws ExecutionException, InterruptedException {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 1, (short) 1),
                    new NewTopic(DLT_TOPIC, 1, (short) 1))).all().get();
        }
    }

    @BeforeEach
    void cleanOutbox() {
        outboxMessageRepository.deleteAll();
    }

    /** Never leaves the broker paused for the next test, even when an assertion failed. */
    @AfterEach
    void resumeBroker() {
        if (isBrokerPaused()) {
            KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }
    }

    @Test
    @DisplayName("Broker down: the row stays PENDING with its first backoff and the failure does not escape")
    void publishPendingMessages_brokerDown_keepsRowPendingAndSchedulesFirstBackoff() {
        // GIVEN
        String paramKey = uniqueKey();
        OutboxMessage pending = outboxMessageRepository.save(
                outboxRow(paramKey, envelope("evt-down", paramKey, 1), OffsetDateTime.now(ZoneOffset.UTC)));
        pauseBroker();

        // WHEN
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);
        assertDoesNotThrow(() -> outboxPublisherService.publishPendingMessages(),
                "A broker outage must never reach the scheduler");
        OffsetDateTime after = OffsetDateTime.now(ZoneOffset.UTC);

        // THEN
        OutboxMessage stored = outboxMessageRepository.findById(pending.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, stored.getStatus(), "The row must not be lost nor discarded");
        assertEquals(1, stored.getRetryCount(), "The failed attempt must be counted");
        assertNull(stored.getPublishedAt(), "A row that was not acknowledged has no publication instant");
        assertBackoffBetween(stored.getNextAttemptAt(), before, after, BACKOFF_BASE_MS);
    }

    @Test
    @DisplayName("Consecutive failures double the backoff and a cycle before it elapses leaves the row untouched")
    void publishPendingMessages_brokerDownForSeveralCycles_growsBackoffExponentially() {
        // GIVEN
        String paramKey = uniqueKey();
        OutboxMessage pending = outboxMessageRepository.save(
                outboxRow(paramKey, envelope("evt-backoff", paramKey, 1), OffsetDateTime.now(ZoneOffset.UTC)));
        pauseBroker();
        long[] expectedDelays = {BACKOFF_BASE_MS, BACKOFF_BASE_MS * 2, BACKOFF_BASE_MS * 4, BACKOFF_MAX_MS};

        for (int attempt = 1; attempt <= expectedDelays.length; attempt++) {
            // WHEN
            OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);
            outboxPublisherService.publishPendingMessages();
            OffsetDateTime after = OffsetDateTime.now(ZoneOffset.UTC);

            // THEN
            OutboxMessage stored = outboxMessageRepository.findById(pending.getId()).orElseThrow();
            assertEquals(OutboxStatus.PENDING, stored.getStatus());
            assertEquals(attempt, stored.getRetryCount(), "Each failed cycle adds one attempt");
            assertBackoffBetween(stored.getNextAttemptAt(), before, after, expectedDelays[attempt - 1]);

            // WHEN a cycle runs before the backoff elapses
            outboxPublisherService.publishPendingMessages();

            // THEN the row is not picked again
            OutboxMessage untouched = outboxMessageRepository.findById(pending.getId()).orElseThrow();
            assertEquals(attempt, untouched.getRetryCount(), "A row inside its backoff window must not be retried");
            assertEquals(stored.getNextAttemptAt(), untouched.getNextAttemptAt());

            waitUntil(stored.getNextAttemptAt());
        }
    }

    @Test
    @DisplayName("Once the broker is back every pending row is published on the same partition, none of them is lost")
    void publishPendingMessages_brokerRestored_publishesEveryPendingRowOnTheSamePartition() {
        // GIVEN
        String paramKey = uniqueKey();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OutboxMessage first = outboxMessageRepository.save(
                outboxRow(paramKey, envelope("evt-v1", paramKey, 1), now.minusSeconds(2)));
        OutboxMessage second = outboxMessageRepository.save(
                outboxRow(paramKey, envelope("evt-v2", paramKey, 2), now.minusSeconds(1)));
        pauseBroker();
        outboxPublisherService.publishPendingMessages();
        assertEquals(OutboxStatus.PENDING, statusOf(first));
        assertEquals(OutboxStatus.PENDING, statusOf(second));

        // WHEN
        KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();

        // THEN
        await().atMost(RECOVERY_TIMEOUT).pollInterval(Duration.ofMillis(500)).untilAsserted(() -> {
            outboxPublisherService.publishPendingMessages();
            assertEquals(OutboxStatus.PUBLISHED, statusOf(first));
            assertEquals(OutboxStatus.PUBLISHED, statusOf(second));
        });
        OutboxMessage published = outboxMessageRepository.findById(first.getId()).orElseThrow();
        assertNotNull(published.getPublishedAt(), "The publication instant must be stored after recovery");

        // The Outbox is at-least-once: a send that timed out may still reach the broker, so the
        // check is on distinct eventIds (consumers deduplicate by eventId), not on record count.
        // The arrival order is not asserted: each row keeps its own backoff, so when v1 fails once
        // more during the recovery, v2 can leave first. Consumers discard the older version (CA4).
        List<ConsumerRecord<String, String>> records = consumeByKey(TOPIC, paramKey, 2);
        assertEquals(Set.of("evt-v1", "evt-v2"), distinctEventIds(records),
                "Both events must arrive after the recovery");
        assertTrue(records.stream().allMatch(record -> record.partition() == records.get(0).partition()),
                "Every event of the parameter must land on the same partition (CA4)");
    }

    @Test
    @DisplayName("Budget exhausted while the broker and the DLT are down: the row stays PENDING and is published on recovery")
    void publishPendingMessages_budgetExhaustedAndDltDown_keepsRowPendingUntilBrokerRecovers() {
        // GIVEN
        String paramKey = uniqueKey();
        String payload = envelope("evt-last-attempt", paramKey, 1);
        OutboxMessage lastAttempt = outboxRow(paramKey, payload, OffsetDateTime.now(ZoneOffset.UTC));
        lastAttempt.setRetryCount(MAX_RETRIES - 1);
        OutboxMessage pending = outboxMessageRepository.save(lastAttempt);
        pauseBroker();

        // WHEN
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);
        outboxPublisherService.publishPendingMessages();
        OffsetDateTime after = OffsetDateTime.now(ZoneOffset.UTC);

        // THEN
        OutboxMessage stored = outboxMessageRepository.findById(pending.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, stored.getStatus(),
                "Without a DLT acknowledgement the row must not be marked DEAD_LETTER");
        assertEquals(MAX_RETRIES - 1, stored.getRetryCount(), "The DLT failure does not consume the budget");
        assertBackoffBetween(stored.getNextAttemptAt(), before, after, BACKOFF_MAX_MS);

        // WHEN the broker is back and the maximum backoff elapses
        KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();
        waitUntil(stored.getNextAttemptAt());

        // THEN
        await().atMost(RECOVERY_TIMEOUT).pollInterval(Duration.ofMillis(500)).untilAsserted(() -> {
            outboxPublisherService.publishPendingMessages();
            assertEquals(OutboxStatus.PUBLISHED, statusOf(pending));
        });
        List<ConsumerRecord<String, String>> records = consumeByKey(TOPIC, paramKey, 1);
        assertFalse(records.isEmpty(), "The event must reach the main topic after the recovery");
        assertEquals(payload, records.get(0).value(), "The payload must travel intact");
    }

    private void pauseBroker() {
        KAFKA.getDockerClient().pauseContainerCmd(KAFKA.getContainerId()).exec();
    }

    private boolean isBrokerPaused() {
        Boolean paused = KAFKA.getDockerClient().inspectContainerCmd(KAFKA.getContainerId())
                .exec().getState().getPaused();
        return Boolean.TRUE.equals(paused);
    }

    private OutboxStatus statusOf(OutboxMessage row) {
        return outboxMessageRepository.findById(row.getId()).orElseThrow().getStatus();
    }

    /**
     * The backoff is computed at the failure instant, which lies between the two bounds.
     */
    private void assertBackoffBetween(OffsetDateTime nextAttemptAt, OffsetDateTime before,
                                      OffsetDateTime after, long expectedDelayMs) {
        assertNotNull(nextAttemptAt, "A failed row must carry its next attempt instant");
        OffsetDateTime earliest = before.plus(Duration.ofMillis(expectedDelayMs - CLOCK_TOLERANCE_MS));
        OffsetDateTime latest = after.plus(Duration.ofMillis(expectedDelayMs + CLOCK_TOLERANCE_MS));
        assertFalse(nextAttemptAt.isBefore(earliest),
                "Backoff shorter than " + expectedDelayMs + " ms: " + nextAttemptAt + " < " + earliest);
        assertFalse(nextAttemptAt.isAfter(latest),
                "Backoff longer than " + expectedDelayMs + " ms: " + nextAttemptAt + " > " + latest);
    }

    private void waitUntil(OffsetDateTime instant) {
        await().atMost(Duration.ofMillis(BACKOFF_MAX_MS * 2)).pollInterval(Duration.ofMillis(100))
                .until(() -> !OffsetDateTime.now(ZoneOffset.UTC).isBefore(instant));
    }

    private String uniqueKey() {
        return "PAR-" + UUID.randomUUID();
    }

    private String envelope(String eventId, String paramKey, int eventVersion) {
        return "{\"event_id\":\"" + eventId
                + "\",\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\""
                + ",\"event_version\":" + eventVersion
                + ",\"timestamp\":\"2026-09-22T14:30:00Z\""
                + ",\"producer\":\"tema-12-backoffice-service\""
                + ",\"payload\":{\"param_key\":\"" + paramKey + "\"}}";
    }

    private OutboxMessage outboxRow(String paramKey, String payload, OffsetDateTime createdAt) {
        OutboxMessage row = new OutboxMessage();
        row.setAggregateType("GlobalParameter");
        row.setAggregateId(paramKey);
        row.setParamKey(paramKey);
        row.setEventType("GLOBAL_CONFIGURATION_CHANGED");
        row.setPayload(payload);
        row.setStatus(OutboxStatus.PENDING);
        row.setCreatedAt(createdAt);
        return row;
    }

    private Set<String> distinctEventIds(List<ConsumerRecord<String, String>> records) {
        Set<String> eventIds = new HashSet<>();
        for (ConsumerRecord<String, String> record : records) {
            String value = record.value();
            int start = value.indexOf("\"event_id\":\"") + "\"event_id\":\"".length();
            eventIds.add(value.substring(start, value.indexOf('"', start)));
        }
        return eventIds;
    }

    private List<ConsumerRecord<String, String>> consumeByKey(String topic, String key, int expected) {
        List<ConsumerRecord<String, String>> collected = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            consumer.subscribe(List.of(topic));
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
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "t6-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(properties);
    }
}

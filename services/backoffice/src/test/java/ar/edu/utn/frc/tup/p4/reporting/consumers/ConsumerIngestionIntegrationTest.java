package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Integration tests of the reporting consumers (US-08): a real PostgreSQL and
 * a real Kafka broker exercise the ingest of a new event, the discard of a
 * duplicate, the dead-lettering of a malformed one and the flag that keeps an
 * optional source off. Only the shared envelope is assumed; payloads are raw.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
class ConsumerIngestionIntegrationTest {

    /** Topic of the always-on challenge consumer (T03). */
    private static final String CHALLENGES_TOPIC = "challenges.events";

    /** Topic of the flag-gated economy consumer (T08, off by default). */
    private static final String ACCOUNTING_TOPIC = "accounting.events";

    /** Dead Letter Topic of the challenge topic. */
    private static final String CHALLENGES_DLT = CHALLENGES_TOPIC + ".DLT";

    /** Producer of the Challenge Engine contract (T03), the value the consumer filters on. */
    private static final String CHALLENGE_ENGINE_PRODUCER = "tema-03-challenges-service";

    /** Producer of the accounting service (T08). */
    private static final String ACCOUNTING_PRODUCER = "tema-08-accounting-service";

    /** Partition key used for the emitted records. */
    private static final String MESSAGE_KEY = "s-1";

    /** Source team recorded by the challenge consumer. */
    private static final String CHALLENGES_SOURCE_TEAM = "T03";

    /** Source team recorded by the economy consumer. */
    private static final String ECONOMY_SOURCE_TEAM = "T08";

    /** How long an asynchronous consumer is allowed to react. */
    private static final Duration ACCEPT_TIMEOUT = Duration.ofSeconds(30);

    /** How long we wait for a record to land on the Dead Letter Topic. */
    private static final Duration DLT_TIMEOUT = Duration.ofSeconds(5);

    /** How long the "flag off" check watches to conclude nothing is consumed. */
    private static final Duration SETTLE_TIMEOUT = Duration.ofSeconds(3);

    /** Real PostgreSQL instance. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Real Kafka broker. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"));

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
        registry.add("spring.kafka.listener.auto-startup", () -> "true");
        registry.add("spring.kafka.producer.key-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.producer.value-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.consumer.auto-offset-reset", () -> "earliest");
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private IngestionCounterRepository counterRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Clears the shared state between tests: the PostgreSQL container is static,
     * so counters and processed events from earlier tests must not leak in.
     */
    @BeforeEach
    void cleanState() {
        processedEventRepository.deleteAll();
        counterRepository.deleteAll();
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                        + "VALUES ('c-1', ?) ON CONFLICT (course_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID);
        jdbcTemplate.update("INSERT INTO reporting.organization_status (organization_id, status, event_timestamp) "
                + "VALUES (?, 'ACTIVE', now()) ON CONFLICT (organization_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("a valid challenge event is ingested and counted as processed")
    void onChallengeEvent_validEnvelope_ingestsAndCounts() {
        // GIVEN a valid CHALLENGE_COMPLETED envelope
        String eventId = UUID.randomUUID().toString();

        // WHEN it is published to challenges.events
        publish(CHALLENGES_TOPIC, MESSAGE_KEY, envelope(eventId, "CHALLENGE_COMPLETED",
                CHALLENGE_ENGINE_PRODUCER, "{\"course_id\":\"c-1\",\"xp_ganada\":10,\"nivel\":2}"));

        // THEN it is stored for the challenge consumer and the T03 counter counts one processed event
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(processedEventRepository.existsByConsumerAndEventId(
                        ChallengeEventConsumer.CONSUMER_NAME, eventId)).isTrue());
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(counterOf(CHALLENGES_SOURCE_TEAM).map(IngestionCounter::getEventsProcessed).orElse(0L))
                        .isEqualTo(1L));
    }

    @Test
    @DisplayName("a repeated event id is discarded as a duplicate")
    void onChallengeEvent_sameEventId_discardsDuplicate() {
        // GIVEN the same envelope published twice
        String eventId = UUID.randomUUID().toString();
        String value = envelope(eventId, "CHALLENGE_COMPLETED", CHALLENGE_ENGINE_PRODUCER,
                "{\"course_id\":\"c-1\",\"xp_ganada\":10,\"nivel\":2}");

        // WHEN both records arrive
        publish(CHALLENGES_TOPIC, MESSAGE_KEY, value);
        publish(CHALLENGES_TOPIC, MESSAGE_KEY, value);

        // THEN one is processed and the other is discarded, each exactly once
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(counterOf(CHALLENGES_SOURCE_TEAM)
                        .map(IngestionCounter::getDuplicatesDiscarded).orElse(0L)).isEqualTo(1L));
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(counterOf(CHALLENGES_SOURCE_TEAM)
                        .map(IngestionCounter::getEventsProcessed).orElse(0L)).isEqualTo(1L));
    }

    @Test
    @DisplayName("a malformed envelope goes to the dead letter topic")
    void onChallengeEvent_malformedEnvelope_deadLetters() {
        // GIVEN a record that is not JSON
        String malformedRecord = "this is not json";

        // WHEN it is published to challenges.events
        publish(CHALLENGES_TOPIC, MESSAGE_KEY, malformedRecord);

        // THEN the counter dead-letters it and the record lands on challenges.events.DLT
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() -> {
            assertThat(counterOf(CHALLENGES_SOURCE_TEAM)
                    .map(IngestionCounter::getDeadLettered).orElse(0L)).isEqualTo(1L);
            assertThat(dltCount(CHALLENGES_DLT)).isGreaterThanOrEqualTo(1L);
        });
    }

    @Test
    @DisplayName("with the flag off an optional source is never consumed")
    void onEconomyEvent_flagOff_doesNotConsume() {
        // GIVEN the T08 flag is off (default)
        String economyEventId = UUID.randomUUID().toString();
        String controlEventId = UUID.randomUUID().toString();

        // WHEN a valid accounting event is published, followed by a challenge control
        publish(ACCOUNTING_TOPIC, MESSAGE_KEY, envelope(economyEventId, "BALANCE_CREDITED",
                ACCOUNTING_PRODUCER, "{\"student_id\":\"u-1\",\"course_id\":\"c-1\",\"amount\":100,\"total_balance\":350}"));
        publish(CHALLENGES_TOPIC, MESSAGE_KEY, envelope(controlEventId, "CHALLENGE_COMPLETED",
                CHALLENGE_ENGINE_PRODUCER, "{\"course_id\":\"c-1\",\"xp_ganada\":10,\"nivel\":2}"));

        // THEN the control proves the consumers are up, and the accounting event was never consumed
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(processedEventRepository.existsByConsumerAndEventId(
                        ChallengeEventConsumer.CONSUMER_NAME, controlEventId)).isTrue());
        await().during(SETTLE_TIMEOUT).atMost(SETTLE_TIMEOUT.plusSeconds(2)).untilAsserted(() ->
                assertThat(counterOf(ECONOMY_SOURCE_TEAM)).isEmpty());
        assertThat(processedEventRepository.existsByConsumerAndEventId(
                EconomyTransactionConsumer.CONSUMER_NAME, economyEventId)).isFalse();
    }

    /**
     * Publishes a record to a topic.
     *
     * @param topic the topic
     * @param key the partition key
     * @param value the envelope text
     */
    private void publish(String topic, String key, String value) {
        kafkaTemplate.send(topic, key, value).join();
    }

    /**
     * Builds a 6-field envelope around a raw payload.
     *
     * @param eventId the event id
     * @param eventType the event type
     * @param producer the producer of the source team
     * @param payloadJson the raw payload
     * @return the envelope text
     */
    private static String envelope(String eventId, String eventType, String producer, String payloadJson) {
        return "{"
                + "\"event_id\":\"" + eventId + "\","
                + "\"event_type\":\"" + eventType + "\","
                + "\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T15:00:00Z\","
                + "\"producer\":\"" + producer + "\","
                + "\"organization_id\":\"" + TestOrganizations.ORGANIZATION_ID_VALUE + "\","
                + "\"payload\":" + payloadJson
                + "}";
    }

    /**
     * Reads the ingestion counter of a source team, if any.
     *
     * @param team the source team (the counter primary key)
     * @return the counter
     */
    private Optional<IngestionCounter> counterOf(String team) {
        return counterRepository.findById(team);
    }

    /**
     * Consumes the Dead Letter Topic once and returns how many records it holds.
     * The consumer assigns the partitions directly (no subscription), so it never
     * joins a group and cannot trigger a rebalance on the broker.
     *
     * @param topic the DLT topic
     * @return the record count, 0 while the topic metadata is not available yet
     */
    private long dltCount(String topic) {
        try (KafkaConsumer<String, String> consumer = newConsumer()) {
            List<PartitionInfo> partitions = consumer.partitionsFor(topic);
            if (partitions == null || partitions.isEmpty()) {
                return 0L;
            }
            List<TopicPartition> topicPartitions = partitions.stream()
                    .map(info -> new TopicPartition(info.topic(), info.partition()))
                    .toList();
            consumer.assign(topicPartitions);
            consumer.seekToBeginning(topicPartitions);
            ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(DLT_TIMEOUT.toMillis()));
            return records.count();
        }
    }

    /**
     * Creates a Consumer for the DLT topic.
     *
     * @return the consumer
     */
    private KafkaConsumer<String, String> newConsumer() {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "consumer-it-" + UUID.randomUUID());
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new KafkaConsumer<>(properties);
    }
}

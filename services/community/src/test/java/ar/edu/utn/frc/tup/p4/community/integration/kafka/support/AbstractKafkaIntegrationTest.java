package ar.edu.utn.frc.tup.p4.community.integration.kafka.support;

import ar.edu.utn.frc.tup.p4.community.support.AbstractRealClientsIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

public abstract class AbstractKafkaIntegrationTest extends AbstractRealClientsIntegrationTest {
    private static final String KAFKA_IMAGE = "apache/kafka-native:3.8.0";
    protected static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse(KAFKA_IMAGE));
    public static final String TOPIC_COURSES = "courses.events";
    public static final String TOPIC_CHALLENGES = "challenges.events";
    protected static final String TOPIC_USERS = "users.events";
    protected static final String TOPIC_FAILING = "community.failing.events";
    protected static final String TOPIC_COURSES_DLT = "courses.events.DLT";
    protected static final String TOPIC_CHALLENGES_DLT = "challenges.events.DLT";
    protected static final String TOPIC_USERS_DLT = "users.events.DLT";
    protected static final String TOPIC_LLM = "llm.events";
    protected static final String TOPIC_LLM_DLT = "llm.events.DLT";
    protected static final String TOPIC_FAILING_DLT = "community.failing.events.DLT";
    protected static final Duration POLL_TIMEOUT = Duration.ofSeconds(5);

    @Autowired
    protected ObjectMapper objectMapper;

    @DynamicPropertySource
    static void kafkaProperties(final DynamicPropertyRegistry registry) {
        registerKafkaProperties(registry);
    }

    /**
     * Registers the shared Testcontainers Kafka broker and enables listeners for an IT class.
     *
     * @param registry dynamic property registry
     */
    public static void registerKafkaProperties(final DynamicPropertyRegistry registry) {
        KAFKA.start();
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.listener.auto-startup", () -> true);
        registry.add("app.outbox.relay.enabled", () -> true);
        registry.add("app.outbox.relay.fixed-delay", () -> 1000);
    }

    // KAFKA is a shared static container across test classes. It is not stopped in @AfterAll
    // to prevent premature shutdown while other test classes share the Spring context/container.
    // Container cleanup is handled by Testcontainers JVM shutdown hook.
    @BeforeAll
    static void setup() throws ExecutionException, InterruptedException {
        ensureTopicsCreated();
    }

    /**
     * Starts the shared Kafka container if needed and creates all test topics idempotently.
     *
     * @throws ExecutionException if topic creation fails with an unexpected broker error
     * @throws InterruptedException if interrupted while awaiting topic creation
     */
    public static void ensureTopicsCreated() throws ExecutionException, InterruptedException {
        KAFKA.start();
        final Properties props = new Properties();
        props.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(props)) {
            for (final NewTopic topic : List.of(
                    new NewTopic(TOPIC_COURSES, 1, (short) 1),
                    new NewTopic(TOPIC_CHALLENGES, 1, (short) 1),
                    new NewTopic(TOPIC_USERS, 1, (short) 1),
                    new NewTopic(TOPIC_FAILING, 1, (short) 1),
                    new NewTopic(TOPIC_COURSES_DLT, 1, (short) 1),
                    new NewTopic(TOPIC_CHALLENGES_DLT, 1, (short) 1),
                    new NewTopic(TOPIC_USERS_DLT, 1, (short) 1),
                    new NewTopic(TOPIC_LLM, 1, (short) 1),
                    new NewTopic(TOPIC_LLM_DLT, 1, (short) 1),
                    new NewTopic(TOPIC_FAILING_DLT, 1, (short) 1))) {
                try {
                    admin.createTopics(Collections.singletonList(topic)).all().get();
                } catch (final ExecutionException e) {
                    if (!(e.getCause() instanceof org.apache.kafka.common.errors.TopicExistsException)) {
                        throw e;
                    }
                }
            }
        }
    }

    protected <T> T parse(final String json, final Class<T> type) throws Exception {
        return objectMapper.readValue(json, type);
    }

    protected JsonNode parseJson(final String json) throws Exception {
        return objectMapper.readTree(json);
    }

    protected <T> List<T> consume(final String topic, final Class<T> type) throws Exception {
        final Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-group-" + UUID.randomUUID());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, true);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(Collections.singleton(topic));
            final long deadline = System.currentTimeMillis() + POLL_TIMEOUT.toMillis();
            final List<T> results = new ArrayList<>();
            while (System.currentTimeMillis() < deadline && results.isEmpty()) {
                final ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(100));
                for (final ConsumerRecord<String, String> rec : records) {
                    results.add(objectMapper.readValue(rec.value(), type));
                }
            }
            return results;
        }
    }

    protected List<String> consumeRaw(final String topic) throws Exception {
        final Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-raw-" + UUID.randomUUID());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, true);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(Collections.singleton(topic));
            final long deadline = System.currentTimeMillis() + POLL_TIMEOUT.toMillis();
            final List<String> results = new ArrayList<>();
            while (System.currentTimeMillis() < deadline && results.isEmpty()) {
                final ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(100));
                for (final ConsumerRecord<String, String> rec : records) {
                    results.add(rec.value());
                }
            }
            return results;
        }
    }
}

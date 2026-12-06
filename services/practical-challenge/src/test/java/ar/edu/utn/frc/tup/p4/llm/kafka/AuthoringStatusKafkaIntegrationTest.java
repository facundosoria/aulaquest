package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationDispatcher;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * The authoring status listener against an embedded broker: it consumes with its own group, settles on
 * a valid event, ignores unowned event types and dead-letters an event that breaks the contract.
 */
@SpringBootTest(properties = {
        "app.llm.kafka.enabled=true",
        "app.llm.kafka.topic=llm.events",
        "app.llm.kafka.group-id=tema-05-practice-service-group",
        "app.llm.kafka.producer=tema-05-practice-service",
        "app.llm.kafka.outbox-interval=60s",
        "app.llm.kafka.dead-letter-topic=llm.events.DLT",
        "app.llm.kafka.consumer-retry-backoff=100ms",
        "app.llm.kafka.consumer-max-attempts=2",
        "app.authoring.llm.events-enabled=true",
        "spring.datasource.url=jdbc:h2:mem:authoring-status-kafka;DB_CLOSE_ON_EXIT=FALSE",
        "spring.kafka.bootstrap-servers=${app.test.authoring.kafka.bootstrap-servers}"
})
@EmbeddedKafka(bootstrapServersProperty = "app.test.authoring.kafka.bootstrap-servers", partitions = 1,
        topics = {"llm.events", "llm.events.DLT", "Product-Domains"})
@DirtiesContext
class AuthoringStatusKafkaIntegrationTest {

    @AfterAll
    static void clearsEmbeddedKafkaProperties() {
        System.clearProperty("spring.embedded.kafka.brokers");
        System.clearProperty("app.test.authoring.kafka.bootstrap-servers");
    }

    private static final String TOPIC = "llm.events";
    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final Duration PATIENCE = Duration.ofSeconds(30);

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @Autowired
    @Qualifier(LlmKafkaConfiguration.TEMPLATE_BEAN)
    private KafkaTemplate<String, String> template;

    @Autowired
    private List<KafkaTemplate<?, ?>> kafkaTemplates;

    @MockitoBean
    private AuthoringOperationDispatcher dispatcher;

    @AfterEach
    void resetsProducerFactories() {
        kafkaTemplates.forEach(kafkaTemplate -> kafkaTemplate.getProducerFactory().reset());
    }

    @Test
    void aValidEventSettlesTheOperationAndOthersAreIgnoredOrDeadLettered() throws Exception {
        UUID request = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        UUID scoreKey = UUID.randomUUID();

        send(scoreKey.toString(), "SCORE_CALCULATED", organization, body("SCORE_CALCULATED", organization,
                "{\"attempt_id\":\"" + scoreKey + "\"}"));
        send(request.toString(), "AUTHORING_CHANGESET_READY", organization, body("AUTHORING_CHANGESET_READY",
                organization, "{\"request_id\":\"" + request + "\",\"course_cohort_id\":\"" + cohort
                        + "\",\"challenge_id\":\"" + challenge + "\",\"status\":\"READY\","
                        + "\"change_set_sha256\":\"" + "b".repeat(64) + "\"}"));

        verify(dispatcher, timeout(PATIENCE.toMillis())).onRemoteStatus(request.toString(), cohort.toString(),
                challenge.toString(), "READY", null);
        verifyNoMoreInteractions(dispatcher);
    }

    @Test
    void anEventThatBreaksTheContractIsDeadLetteredWithoutSettling() throws Exception {
        UUID request = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        String invalid = body("AUTHORING_CHANGESET_FAILED", organization,
                "{\"request_id\":\"" + request + "\",\"status\":\"FAILED\"}");

        send(request.toString(), "AUTHORING_CHANGESET_FAILED", organization, invalid);

        try (Consumer<String, String> consumer = deadLetterConsumer()) {
            embeddedKafka.consumeFromAnEmbeddedTopic(consumer, "llm.events.DLT");
            await().atMost(PATIENCE).untilAsserted(() -> {
                ConsumerRecord<String, String> dead = KafkaTestUtils.getSingleRecord(consumer, "llm.events.DLT",
                        Duration.ofSeconds(2));
                assertThat(dead.key()).isEqualTo(request.toString());
            });
        }
        verify(dispatcher, never()).onRemoteStatus(any(), any(), any(), any(), any());
    }

    private void send(String key, String type, UUID organization, String body) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, key, body);
        header(record, "eventId", eventIdOf(body));
        header(record, "eventType", type);
        header(record, "traceparent", TRACEPARENT);
        header(record, "X-Request-Id", "req-" + key.substring(0, 8));
        header(record, "organization_id", organization.toString());
        template.send(record).get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String eventIdOf(String body) {
        int start = body.indexOf("\"event_id\":\"") + "\"event_id\":\"".length();
        return body.substring(start, start + 36);
    }

    private static String body(String type, UUID organization, String payload) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + type + "\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-29T12:00:00Z\",\"producer\":\"tema-07-llm-service\","
                + "\"payload\":" + payload + ",\"organization_id\":\"" + organization + "\"}";
    }

    private Consumer<String, String> deadLetterConsumer() {
        Map<String, Object> values = new HashMap<>(KafkaTestUtils.consumerProps(
                "authoring-dlt-" + UUID.randomUUID(), "true", embeddedKafka));
        values.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new DefaultKafkaConsumerFactory<>(values, new StringDeserializer(), new StringDeserializer())
                .createConsumer();
    }
}

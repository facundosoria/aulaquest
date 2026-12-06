package ar.edu.utn.frc.tup.p4.administration.consumers;

import ar.edu.utn.frc.tup.p4.administration.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.configs.OutboxPublisherProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Integration test of the consume cycle with deduplication by eventId (US-02 T5b).
 * Exercises the real cycle: produces a message using StringSerializer through a broker started
 * by Testcontainers, deserializes it using StringDeserializer, dispatches it to the KafkaListener,
 * and evaluates idempotency.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@Tag("integration")
class ReferenceConfigConsumerIntegrationTest {

    /** Real broker for the consume cycle: the platform Kafka belongs to another team. */
    @Container
    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

    /** How long a round trip through the broker is allowed to take. */
    private static final Duration ROUND_TRIP_TIMEOUT = Duration.ofSeconds(30);

    /** How long we wait before concluding that a duplicate was not accepted again. */
    private static final Duration SETTLE_TIMEOUT = Duration.ofSeconds(5);

    /** Acknowledgement timeout for each produced record. */
    private static final long SEND_TIMEOUT_SECONDS = 20L;

    /** KafkaTemplate for publishing string messages directly. */
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    /** Configuration properties of the Outbox publisher. */
    @Autowired
    private OutboxPublisherProperties outboxPublisherProperties;

    /** In-memory registry spy used to verify deduplication. */
    @MockitoSpyBean
    private ProcessedEventRegistry processedEventRegistry;

    /**
     * Points the application at the container broker and turns the listeners on.
     *
     * @param registry dynamic property registry to inject properties at runtime
     */
    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.listener.auto-startup", () -> "true");
        registry.add("spring.kafka.consumer.auto-offset-reset", () -> "earliest");
        registry.add("spring.kafka.producer.key-serializer",
                () -> "org.apache.kafka.common.serialization.StringSerializer");
        registry.add("spring.kafka.producer.value-serializer",
                () -> "org.apache.kafka.common.serialization.StringSerializer");
    }

    /**
     * Builds the six-field envelope JSON string mandated by the platform contract.
     *
     * @param eventId unique event identifier
     * @param paramKey parameter key
     * @param version parameter version
     * @return serialized JSON envelope
     */
    private String envelope(String eventId, String paramKey, int version) {
        return String.format("{"
                + "\"event_id\":\"%s\","
                + "\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\","
                + "\"event_version\":1,"
                + "\"timestamp\":\"2026-09-20T12:00:00Z\","
                + "\"producer\":\"tema-12-backoffice-service\","
                + "\"payload\":{\"param_key\":\"%s\",\"version\":%d}"
                + "}", eventId, paramKey, version);
    }

    /**
     * Publishes one event using the parameter key as Kafka Message Key (CA4)
     * and blocks until the broker acknowledges it.
     *
     * @param eventId event identifier
     * @param paramKey parameter key
     * @param version parameter version
     * @throws InterruptedException if interrupted during send
     * @throws ExecutionException if send execution fails
     * @throws TimeoutException if send times out
     */
    private void publish(String eventId, String paramKey, int version)
            throws InterruptedException, ExecutionException, TimeoutException {
        kafkaTemplate.send(outboxPublisherProperties.getTopic(), paramKey, envelope(eventId, paramKey, version))
                .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("An event published to the real broker reaches the consumer and is accepted")
    void consumeCycle_eventPublishedToTheBroker_reachesTheConsumerAndIsAccepted() throws Exception {
        // GIVEN
        String paramKey = "par_" + UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();
        int accepted = processedEventRegistry.processedCount();

        // WHEN
        publish(eventId, paramKey, 1);

        // THEN
        await().atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() ->
                verify(processedEventRegistry).shouldProcess(eventId, paramKey, 1));
        assertThat(processedEventRegistry.processedCount()).isEqualTo(accepted + 1);
    }

    @Test
    @DisplayName("The parameter key survives the round trip as the Kafka Message Key (CA4)")
    void consumeCycle_publishedWithParamKey_theConsumerReceivesItAsMessageKey() throws Exception {
        // GIVEN
        String paramKey = "par_" + UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();

        // WHEN
        publish(eventId, paramKey, 1);

        // THEN
        await().atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() ->
                verify(processedEventRegistry).shouldProcess(eventId, paramKey, 1));
    }

    @Test
    @DisplayName("The same eventId delivered twice is accepted only once (deduplication)")
    void consumeCycle_sameEventIdPublishedTwice_isAcceptedOnlyOnce() throws Exception {
        // GIVEN
        String paramKey = "par_" + UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();
        int accepted = processedEventRegistry.processedCount();

        // WHEN
        publish(eventId, paramKey, 1);
        publish(eventId, paramKey, 1);

        // THEN
        await().atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() ->
                verify(processedEventRegistry, times(2)).shouldProcess(eventId, paramKey, 1));
        assertThat(processedEventRegistry.processedCount()).isEqualTo(accepted + 1);
    }

    @Test
    @DisplayName("An outdated version arriving after a newer one is discarded")
    void consumeCycle_outdatedVersionAfterANewerOne_isDiscarded() throws Exception {
        // GIVEN
        String paramKey = "par_" + UUID.randomUUID();
        String newerEventId = UUID.randomUUID().toString();
        String outdatedEventId = UUID.randomUUID().toString();
        int accepted = processedEventRegistry.processedCount();

        publish(newerEventId, paramKey, 2);
        await().atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() ->
                verify(processedEventRegistry).shouldProcess(newerEventId, paramKey, 2));

        // WHEN
        publish(outdatedEventId, paramKey, 1);

        // THEN
        await().atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() ->
                verify(processedEventRegistry).shouldProcess(outdatedEventId, paramKey, 1));
        await().during(SETTLE_TIMEOUT).atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() ->
                assertThat(processedEventRegistry.processedCount()).isEqualTo(accepted + 1));
    }

    @Test
    @DisplayName("Events of different parameters are consumed independently")
    void consumeCycle_eventsOfDifferentParameters_areConsumedIndependently() throws Exception {
        // GIVEN
        String firstParamKey = "par_" + UUID.randomUUID();
        String secondParamKey = "par_" + UUID.randomUUID();
        String firstEventId = UUID.randomUUID().toString();
        String secondEventId = UUID.randomUUID().toString();
        int accepted = processedEventRegistry.processedCount();

        // WHEN
        publish(firstEventId, firstParamKey, 7);
        publish(secondEventId, secondParamKey, 1);

        // THEN
        await().atMost(ROUND_TRIP_TIMEOUT).untilAsserted(() -> {
            verify(processedEventRegistry).shouldProcess(firstEventId, firstParamKey, 7);
            verify(processedEventRegistry).shouldProcess(secondEventId, secondParamKey, 1);
        });
        assertThat(processedEventRegistry.processedCount()).isEqualTo(accepted + 2);
    }
}

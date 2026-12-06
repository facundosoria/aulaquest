package ar.edu.utn.frc.tup.p4.administration.consumers;

import ar.edu.utn.frc.tup.p4.administration.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.configs.OutboxPublisherProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Reference consumer of the administration domain events (US-02 T4).
 * Validates the Outbox to Kafka consume cycle and enforces idempotency
 * by event id and parameter version before accepting an event.
 * Malformed envelopes (poison pills) are forwarded to the Dead Letter Topic.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReferenceConfigConsumer {

    /** Idempotency registry used to discard duplicate events. */
    private final ProcessedEventRegistry processedEventRegistry;

    /** JSON mapper used to inspect the event envelope. */
    private final ObjectMapper objectMapper;

    /** Settings of the outbox publisher (source topic). */
    private final OutboxPublisherProperties outboxPublisherProperties;

    /** Kafka client used to forward malformed events to the Dead Letter Topic. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /**
     * Consumes a configuration event and accepts it only when it is not a duplicate.
     *
     * @param record the Kafka record (key = parameter key, value = envelope).
     */
    @KafkaListener(
            topics = "${outbox.publisher.topic}",
            groupId = "${outbox.consumer.group-id}")
    public void onConfigurationChanged(ConsumerRecord<String, String> record) {
        try {
            JsonNode envelope = objectMapper.readTree(record.value());
            String eventId = envelope.path("event_id").asText(null);
            int eventVersion = envelope.path("event_version").asInt(0);
            String paramKey = record.key() != null
                    ? record.key()
                    : envelope.path("payload").path("param_key").asText(null);
            Integer version = envelope.path("payload").has("version")
                    ? envelope.path("payload").path("version").asInt()
                    : null;
            if (processedEventRegistry.shouldProcess(eventId, paramKey, version)) {
                log.info("Reference consumer accepted event {} (v{}) for parameter {}",
                        eventId, eventVersion, paramKey);
            } else {
                log.debug("Reference consumer discarded duplicate event {} (v{}) for parameter {}",
                        eventId, eventVersion, paramKey);
            }
        } catch (JsonProcessingException jsonProcessingException) {
            log.error("Malformed envelope in topic {}: {}", outboxPublisherProperties.getTopic(),
                    record.value(), jsonProcessingException);
            kafkaTemplate.send(outboxPublisherProperties.getDltTopic(), record.key(), record.value());
        }
    }
}

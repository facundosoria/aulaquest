package ar.edu.utn.frc.tup.p4.administration.consumers;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterCatalogService;
import ar.edu.utn.frc.tup.p4.common.events.PlatformEventTypes;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes and validates parameter catalog declaration events.
 * <p>The event travels in the topic of each microservice's own domain,
 * next to the events the ingestion consumers read, so this listener has
 * its own consumer group and ignores everything that is not a catalog
 * declaration: unreadable or unrelated records belong to the ingestion
 * consumers, which already dead-letter them.</p>
 */
@Component
@ConditionalOnProperty(name = "parameters.catalog.consumer.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings("checkstyle:MagicNumber")
public class ParameterCatalogConsumer {
    /** Reason used when the catalog event cannot be deserialized. */
    private static final String MALFORMED_ENVELOPE = "malformed envelope";
    /**
     * Reason used when the envelope does not carry event_version 1
     * (contratos-kafka v11).
     */
    private static final String BAD_EVENT_VERSION = "bad event_version";
    /** The only envelope version accepted by the platform. */
    private static final int SUPPORTED_EVENT_VERSION = 1;
    /** Event type handled by this consumer. */
    static final String EVENT_TYPE = PlatformEventTypes.PARAMETER_CATALOG_DECLARED;
    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "parameter-catalog-consumer";
    /** Maximum size of a catalog message. */
    private static final int MAX_MESSAGE_BYTES = 256 * 1024;
    /** Maximum number of parameter entries accepted in one catalog event. */
    private static final int MAX_CATALOG_ENTRIES = 100;
    /** JSON mapper used to read the envelope. */
    private final ObjectMapper objectMapper;
    /** Service that validates and stores the declared catalog. */
    private final ParameterCatalogService parameterCatalogService;
    /** Idempotency registry used to discard duplicate events. */
    private final ProcessedEventRegistry processedEventRegistry;
    /** Dead Letter Topic publisher for invalid catalog events. */
    private final DeadLetterPublisher deadLetterPublisher;

    /**
     * Processes a catalog declaration record and routes invalid catalog data
     * to the DLT.
     *
     * @param record Kafka record from the domain topic of a microservice
     */
    @KafkaListener(topics = "#{'${parameters.catalog.topics}'.split(',')}",
            groupId = "${parameters.catalog.consumer.group-id:tema-12-backoffice-catalog-group}",
            properties = "auto.offset.reset=earliest")
    @Transactional
    public void onCatalogEvent(ConsumerRecord<String, String> record) {
        // Cheap filter first: the topic carries every other event of the domain.
        if (record.value() == null || !record.value().contains(EVENT_TYPE)) {
            return;
        }
        if (record.value().getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), "message exceeds 256 KB");
            return;
        }
        ParameterCatalogEventDto event;
        try {
            JsonNode root = objectMapper.readTree(record.value());
            JsonNode type = root.get("event_type");
            if (type != null && !type.isNull() && !EVENT_TYPE.equals(type.asText())) {
                log.debug("Ignored non-catalog record on {} offset={}", record.topic(), record.offset());
                return;
            }
            event = objectMapper.treeToValue(root, ParameterCatalogEventDto.class);
        } catch (JsonProcessingException exception) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), MALFORMED_ENVELOPE);
            return;
        }
        if (event.getEventId() == null) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), MALFORMED_ENVELOPE);
            return;
        }
        if (event.getEventVersion() == null || event.getEventVersion() != SUPPORTED_EVENT_VERSION) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), BAD_EVENT_VERSION);
            return;
        }
        if (event.getPayload() == null || event.getPayload().getOwnerMicroservice() == null
                || event.getPayload().getCatalogVersion() == null || event.getPayload().getParameters() == null) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), MALFORMED_ENVELOPE);
            return;
        }
        if (event.getPayload().getParameters().size() > MAX_CATALOG_ENTRIES) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), "too many entries");
            return;
        }
        if (!processedEventRegistry.shouldProcessPlatformEvent(
                event.getEventId(), EVENT_TYPE, record.topic(), CONSUMER_NAME)) {
            return;
        }
        try {
            parameterCatalogService.receive(event, record.key(), record.topic());
        } catch (IllegalArgumentException exception) {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), exception.getMessage());
        }
    }
}

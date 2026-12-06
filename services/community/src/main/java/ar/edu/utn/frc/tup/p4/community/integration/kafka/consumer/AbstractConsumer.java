package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Base consumer with producer/version validation, and dead letter behavior.
 */
@SuppressWarnings("PMD.CommentSize")
public abstract class AbstractConsumer {

    /** Logger of this consumer. */
    private static final Logger LOG = LoggerFactory.getLogger(AbstractConsumer.class);

    /** Deserializer of the envelope JSON. */
    private final ObjectMapper objectMapper;

    /** Deduplication store. */
    private final ProcessedEventRepository processedEventRepository;

    /** Producer accepted by this consumer, null to accept any. */
    private final String expectedProducer;

    /** Event version accepted by this consumer. */
    private final int expectedEventVersion;

    /**
     * Constructor with dependency injection.
     *
     * @param pObjectMapper deserializer of the envelope JSON
     * @param pProcessedEventRepository deduplication store
     * @param pExpectedProducer producer accepted by this consumer, null to accept any
     * @param pExpectedEventVersion event version accepted by this consumer
     */
    protected AbstractConsumer(
            final ObjectMapper pObjectMapper,
            final ProcessedEventRepository pProcessedEventRepository,
            final String pExpectedProducer,
            final int pExpectedEventVersion) {
        this.objectMapper = pObjectMapper;
        this.processedEventRepository = pProcessedEventRepository;
        this.expectedProducer = pExpectedProducer;
        this.expectedEventVersion = pExpectedEventVersion;
    }

    /**
     * Validates and dispatches a single record.
     *
     * @param record the raw envelope JSON
     * @param topic the topic the record came from
     * @param acknowledgment the offset acknowledgment
     */
    public void handle(final String record, final String topic, final Acknowledgment acknowledgment) {
        handle(record, topic, acknowledgment, null);
    }

    /**
     * Validates and dispatches one record, reconciling envelope and header organization values.
     * @param record raw envelope JSON
     * @param topic source topic
     * @param acknowledgment offset acknowledgment
     * @param organizationHeader Kafka organization header, if present
     */
    public void handle(final String record, final String topic, final Acknowledgment acknowledgment,
            final String organizationHeader) {
        final Envelope envelope = parseEnvelope(record);
        if (envelope == null || envelope.eventId() == null || envelope.eventId().isBlank()) {
            LOG.warn("Discarding event without a valid event_id from topic={}: record={}", topic, record);
            acknowledgment.acknowledge();
            return;
        }
        if (expectedProducer != null && !expectedProducer.equals(envelope.producer())) {
            LOG.warn("Discarding event from a different producer: expected={}, got={}",
                    expectedProducer, envelope.producer());
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != expectedEventVersion) {
            LOG.warn("Discarding event with unexpected version: expected={}, got={}",
                    expectedEventVersion, envelope.eventVersion());
            acknowledgment.acknowledge();
            return;
        }
        final UUID headerOrganizationId = parseOrganizationHeader(organizationHeader);
        if (envelope.organizationId() == null && requiresOrganization(envelope.eventType())) {
            throw new IllegalArgumentException("Event is missing organization_id");
        }
        if (headerOrganizationId != null && envelope.organizationId() != null
                && !envelope.organizationId().equals(headerOrganizationId)) {
            throw new IllegalArgumentException("Envelope and header organization_id values differ");
        }
        final Envelope event = envelope;
        try {
            UUID.fromString(envelope.eventId());
        } catch (final IllegalArgumentException e) {
            LOG.error("Invalid event_id format: {}", envelope.eventId(), e);
            throw new IllegalArgumentException("Invalid event_id format", e);
        }

        processEvent(event, event.payload(), topic);
        acknowledgment.acknowledge();
    }

    /**
     * Extracts the optional organization header from a Kafka record.
     * @param record consumer record
     * @return organization header value, or null when absent
     */
    protected String organizationHeader(final ConsumerRecord<?, ?> record) {
        final Header header = record.headers().lastHeader("organization_id");
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    /**
     * Tells whether an event type needs an organization_id. Types that do not (unhandled or
     * platform-wide ones) reach {@link #processEvent} without it instead of failing to the DLT.
     * @param eventType event type of the envelope
     * @return true when a missing organization_id must be rejected
     */
    protected boolean requiresOrganization(final String eventType) {
        return true;
    }

    /**
     * Requires the organization carried by the event.
     * @param envelope validated event envelope
     * @return resolved organization identifier
     */
    protected UUID resolveOrganization(final Envelope envelope) {
        if (envelope.organizationId() == null) {
            throw new IllegalArgumentException("Event is missing organization_id");
        }
        return envelope.organizationId();
    }

    /**
     * Tells whether an event was processed for the same organization and topic.
     * @param eventId event identifier
     * @param topic consumer topic
     * @param organizationId organization identifier
     * @return true when already processed in that organization/topic scope
     */
    protected boolean isAlreadyProcessed(final UUID eventId, final String topic, final UUID organizationId) {
        return processedEventRepository != null
                && processedEventRepository.exists(eventId, topic, organizationId);
    }

    /**
     * Marks an event as processed for the organization and topic.
     * @param eventId event identifier
     * @param topic consumer topic
     * @param organizationId organization identifier
     * @return true if newly marked
     */
    protected boolean markProcessed(final UUID eventId, final String topic, final UUID organizationId) {
        return processedEventRepository == null
                || processedEventRepository.markProcessed(eventId, topic, organizationId);
    }

    /**
     * Handles the payload of an already validated event.
     *
     * @param envelope the validated envelope
     * @param payload the event payload
     * @param topic the topic the record came from
     */
    protected abstract void processEvent(Envelope envelope, JsonNode payload, String topic);

    private Envelope parseEnvelope(final String record) {
        try {
            return objectMapper.readValue(record, Envelope.class);
        } catch (final JsonProcessingException e) {
            LOG.error("Failed to parse envelope", e);
            throw new IllegalArgumentException("Failed to parse envelope", e);
        }
    }

    private static UUID parseOrganizationHeader(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid organization_id Kafka header", exception);
        }
    }
}

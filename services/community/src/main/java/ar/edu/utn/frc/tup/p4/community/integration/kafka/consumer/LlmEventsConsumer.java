package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentResolution;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteResolutionService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code llm.events} and completes agent notes with
 * {@code AGENT_MENTION_RESOLVED} (D19). Other event types, and answers meant
 * for the chat, are acknowledged and ignored.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class LlmEventsConsumer extends AbstractConsumer {

    /** Event type carrying the answer to a mention. */
    private static final String AGENT_MENTION_RESOLVED = "AGENT_MENTION_RESOLVED";

    /** Source of the mentions this service sends. */
    private static final String SOURCE_COMMUNITY = "COMMUNITY";

    /** Contract version consumed from {@code llm.events}. */
    private static final int EXPECTED_VERSION = 1;

    /** Logger of the llm consumer. */
    private static final Logger LOG = LoggerFactory.getLogger(LlmEventsConsumer.class);

    /** Service completing the notes. */
    private final AgentNoteResolutionService resolutionService;

    /**
     * Constructor with dependency injection.
     *
     * @param pObjectMapper Jackson mapper used to read the envelope
     * @param pProcessedEventRepository deduplication store of processed events
     * @param pResolutionService service completing the notes
     * @param llmProducer expected producer of {@code llm.events}
     */
    public LlmEventsConsumer(
            final ObjectMapper pObjectMapper,
            final ProcessedEventRepository pProcessedEventRepository,
            final AgentNoteResolutionService pResolutionService,
            @Value("${app.events.llm.producer:tema-07-llm-service}") final String llmProducer) {
        super(pObjectMapper, pProcessedEventRepository, llmProducer, EXPECTED_VERSION);
        this.resolutionService = pResolutionService;
    }

    /**
     * Adapts a {@code llm.events} record and delegates validation and dispatch
     * to {@link #handle}.
     *
     * @param record raw envelope record
     * @param acknowledgment offset acknowledgment
     */
    @KafkaListener(
            topics = "${app.events.llm.topic:llm.events}",
            groupId = "${app.events.llm.group-id:community-service-llm}")
    public void listen(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment) {
        handle(record.value(), record.topic(), acknowledgment);
    }

    /**
     * Only the handled types need an organization; other event types are skipped
     * before the organization check.
     *
     * @param eventType event type of the envelope
     * @return true for the types this consumer processes
     */
    @Override
    protected boolean requiresOrganization(final String eventType) {
        return AGENT_MENTION_RESOLVED.equals(eventType);
    }

    /**
     * Handles {@code AGENT_MENTION_RESOLVED} with {@code source: COMMUNITY}.
     *
     * @param envelope validated envelope
     * @param payload event payload
     * @param topic event topic
     */
    @Override
    protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
        final String eventType = envelope.eventType();
        if (!AGENT_MENTION_RESOLVED.equals(eventType)) {
            LOG.debug("Ignoring event_type={} on llm.events", eventType);
            return;
        }
        if (!SOURCE_COMMUNITY.equals(text(payload, "source"))) {
            return;
        }
        final UUID eventId = UUID.fromString(envelope.eventId());
        final UUID organizationId = resolveOrganization(envelope);
        if (isAlreadyProcessed(eventId, topic, organizationId)) {
            LOG.info("Ignoring duplicate event event_id={} on topic={}", eventId, topic);
            return;
        }

        final AgentResolution resolution = new AgentResolution(
                requiredUuid(payload, "request_id"),
                requiredUuid(payload, "course_cohort_id"),
                AgentNoteStatus.fromResolution(text(payload, "status")),
                text(payload, "reply_text"),
                citations(payload));
        resolutionService.resolve(eventId, topic, organizationId, resolution);
    }

    private static String text(final JsonNode payload, final String fieldName) {
        final JsonNode node = payload == null ? null : payload.get(fieldName);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new IllegalArgumentException(AGENT_MENTION_RESOLVED + " with non-textual " + fieldName);
        }
        return node.asText();
    }

    private static UUID requiredUuid(final JsonNode payload, final String fieldName) {
        final String value = text(payload, fieldName);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(AGENT_MENTION_RESOLVED + " without " + fieldName);
        }
        try {
            return UUID.fromString(value);
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException(AGENT_MENTION_RESOLVED + " with a malformed " + fieldName, e);
        }
    }

    private static String citations(final JsonNode payload) {
        final JsonNode node = payload.get("citations");
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException(AGENT_MENTION_RESOLVED + " with non-array citations");
        }
        return node.toString();
    }
}

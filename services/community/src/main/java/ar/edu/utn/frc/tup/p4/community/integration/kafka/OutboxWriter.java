package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Transactional outbox writer persisting event envelopes to outbox_events.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class OutboxWriter {

    /** Default event version for platform message envelope. */
    private static final int EVENT_VERSION = 1;

    /** Shape accepted for W3C trace context headers. */
    private static final Pattern TRACEPARENT =
            Pattern.compile("[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");

    /** Shape accepted for request correlation identifiers. */
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** Transactional JDBC access for outbox insertion. */
    private final JdbcTemplate jdbcTemplate;

    /** Jackson object mapper for envelope serialization. */
    private final ObjectMapper objectMapper;

    /** Configured producer service identifier. */
    private final String producer;

    /**
     * Constructs the outbox writer with database and serialization dependencies.
     *
     * @param pJdbcTemplate JDBC template
     * @param pObjectMapper Jackson mapper
     * @param pProducer producer name identifier
     */
    public OutboxWriter(final JdbcTemplate pJdbcTemplate,
                        final ObjectMapper pObjectMapper,
                        @Value("${app.events.producer:tema-14-community-service}") final String pProducer) {
        this.jdbcTemplate = pJdbcTemplate;
        this.objectMapper = pObjectMapper;
        this.producer = pProducer;
    }

    /**
     * Appends an event to the outbox inside the caller's active database transaction.
     * The organization comes from the persisted cohort community, never from request input.
     *
     * @param topic destination Kafka topic
     * @param key partition message key
     * @param eventType screaming snake case event type
     * @param payload event-specific payload object
     * @param cohortId cohort owning the event payload
     * @return generated unique event identifier
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(final String topic, final String key, final String eventType,
            final Object payload, final UUID cohortId) {
        final UUID eventId = UUID.randomUUID();
        final Instant now = Instant.now();
        final UUID organizationId = jdbcTemplate.queryForObject(
                "SELECT organization_id FROM cohort_communities WHERE cohort_id = ?",
                UUID.class,
                cohortId);
        final String traceparent = requestHeader("traceparent", TRACEPARENT);
        final String requestId = requestHeader(IdentityHeaders.REQUEST_ID, REQUEST_ID);

        final Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", eventId);
        envelope.put("event_type", eventType);
        envelope.put("event_version", EVENT_VERSION);
        envelope.put("timestamp", now.toString());
        envelope.put("producer", producer);
        envelope.put("organization_id", organizationId);
        envelope.put("payload", payload);

        final String envelopeJson;
        try {
            envelopeJson = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox event payload", e);
        }

        jdbcTemplate.update(
                "INSERT INTO outbox_events (id, topic, message_key, event_type, payload, created_at, "
                        + "organization_id, traceparent, request_id) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)",
                eventId, topic, key, eventType, envelopeJson, Timestamp.from(now), organizationId,
                traceparent, requestId);

        return eventId;
    }

    private static String requestHeader(final String name, final Pattern acceptedShape) {
        final var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return null;
        }
        final String value = servletAttributes.getRequest().getHeader(name);
        return value != null && acceptedShape.matcher(value).matches() ? value : null;
    }
}

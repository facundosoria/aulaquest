package ar.edu.utn.frc.tup.p4.services.kafka;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adapter that serializes events in snake_case with ISO dates and headers.
 */
@SuppressWarnings("PMD.GodClass")
@Service
public final class KafkaEventPublisher {

    /** Number of bytes in a W3C trace ID. */
    private static final int TRACE_ID_BYTES = 16;

    /** Number of bytes in a W3C parent ID. */
    private static final int PARENT_ID_BYTES = 8;

    /** W3C Trace Context traceparent pattern version 00. */
    private static final Pattern W3C_TRACEPARENT =
            Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}$");

    /** All-zero 16-byte trace ID in hex. */
    private static final String ZERO_TRACE_ID = "0".repeat(32);

    /** All-zero 8-byte parent ID in hex. */
    private static final String ZERO_PARENT_ID = "0".repeat(16);

    /** Kafka client used to send serialized event envelopes. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /** Kafka integration settings, including the Courses domain topic. */
    private final KafkaIntegrationProperties properties;

    /** Serializer of the platform wire format. */
    private final KafkaEventWire wire;

    /** Reads the organization of the persisted cohort after an async commit. */
    private final JdbcTemplate jdbcTemplate;

    /** Creates the production publisher with a persisted resource lookup.
     * @param template Kafka client
     * @param integrationProperties topic configuration
     * @param eventWire event serializer
     * @param database persisted organization lookup
     */
    @Autowired
    public KafkaEventPublisher(KafkaTemplate<String, String> template,
                               KafkaIntegrationProperties integrationProperties,
                               KafkaEventWire eventWire,
                               JdbcTemplate database) {
        this.kafkaTemplate = Objects.requireNonNull(template);
        this.properties = Objects.requireNonNull(integrationProperties);
        this.wire = Objects.requireNonNull(eventWire);
        this.jdbcTemplate = Objects.requireNonNull(database);
    }

    /**
     * Publishes an already validated event to the Courses domain topic.
     * @param messageKey entity key used to preserve relative event order
     * @param event event envelope to publish
     * @return asynchronous Kafka send result
     */
    public CompletableFuture<SendResult<String, String>> publish(
            String messageKey, EventEnvelope<?> event) {
        return publishTo(properties.getCourseEventsTopic(), messageKey, event);
    }

    /**
     * Publishes an already validated event to a topic owned by another service.
     * @param topic destination topic
     * @param messageKey entity key used to preserve relative event order
     * @param event event envelope to publish
     * @return asynchronous Kafka send result
     */
    public CompletableFuture<SendResult<String, String>> publishTo(
            String topic, String messageKey, EventEnvelope<?> event) {
        EventEnvelope<?> scopedEvent = scoped(event);
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, messageKey, wire.serialize(scopedEvent));
        addHeaders(record, scopedEvent);
        return kafkaTemplate.send(record);
    }

    /**
     * Publishes an event that does not belong to an organization.
     * @param topic destination topic
     * @param messageKey key used to preserve event order
     * @param event event envelope without organization
     * @return asynchronous Kafka send result
     */
    public CompletableFuture<SendResult<String, String>> publishGlobalTo(
            String topic, String messageKey, EventEnvelope<?> event) {
        if (event.organizationId() != null) {
            throw new IllegalArgumentException("A global event must not carry an organization");
        }
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, messageKey, wire.serialize(event));
        addHeaders(record, event);
        return kafkaTemplate.send(record);
    }

    private EventEnvelope<?> scoped(EventEnvelope<?> event) {
        UUID organizationId = resourceOrganization(event);
        if (organizationId == null) {
            throw new IllegalStateException(
                    "Event " + event.eventType() + " has no persisted organization to publish under");
        }
        if (event.organizationId() != null && !event.organizationId().equals(organizationId)) {
            throw new IllegalStateException("Event " + event.eventType()
                    + " organization_id does not match its persisted resource");
        }
        OrganizationScope.requireVisible(organizationId);
        return event.forOrganization(organizationId);
    }

    private UUID resourceOrganization(EventEnvelope<?> event) {
        if (jdbcTemplate == null) {
            return null;
        }
        try {
            JsonNode payload = wire.readEnvelope(wire.serialize(event)).payload();
            String raw = findIdentifier(payload, "course_cohort_id");
            if (raw == null) {
                raw = findIdentifier(payload, "correlation_id");
            }
            // SURVEY_SUMMARY_CLOSED names its cohort course_id.
            if (raw == null) {
                raw = findIdentifier(payload, "course_id");
            }
            if (raw == null) {
                return null;
            }
            UUID cohortId = UUID.fromString(raw);
            return jdbcTemplate.queryForObject(
                    "SELECT b.organization_id FROM course_cohort c "
                            + "JOIN course_base b ON b.id = c.course_base_id WHERE c.id = ?",
                    UUID.class, cohortId);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid event payload", exception);
        } catch (EmptyResultDataAccessException exception) {
            return null;
        }
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private String findIdentifier(JsonNode node, String fieldName) {
        if (node.isObject()) {
            JsonNode value = node.get(fieldName);
            if (value != null && value.isValueNode() && !value.asText().isBlank()) {
                return value.asText();
            }
            Iterator<JsonNode> children = node.elements();
            while (children.hasNext()) {
                String nested = findIdentifier(children.next(), fieldName);
                if (nested != null) {
                    return nested;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String nested = findIdentifier(child, fieldName);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    /**
     * Attaches required platform Kafka headers to the outbound record.
     * @param record target ProducerRecord
     * @param event event envelope
     */
    private void addHeaders(ProducerRecord<String, String> record, EventEnvelope<?> event) {
        String eventId = event.eventId() != null ? event.eventId().toString() : UUID.randomUUID().toString();
        String eventType = event.eventType() != null ? event.eventType() : "";
        record.headers().add("eventId", eventId.getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", eventType.getBytes(StandardCharsets.UTF_8));
        if (event.organizationId() != null) {
            record.headers().add("organization_id",
                    event.organizationId().toString().getBytes(StandardCharsets.UTF_8));
        }
        record.headers().add("X-Request-Id", resolveRequestId().getBytes(StandardCharsets.UTF_8));
        record.headers().add("traceparent", resolveTraceparent().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Resolves incoming traceparent or generates a valid W3C traceparent.
     * @return W3C traceparent string
     */
    private String resolveTraceparent() {
        String candidate = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest incoming = attributes.getRequest();
            candidate = incoming.getHeader("traceparent");
        }
        if (candidate == null || candidate.isBlank()) {
            candidate = MDC.get("traceparent");
        }
        if (isValidTraceparent(candidate)) {
            return candidate.trim();
        }
        return generateTraceparent();
    }

    /**
     * Validates whether a candidate string is a valid W3C traceparent.
     * @param candidate traceparent string to validate
     * @return true if candidate matches W3C specification with non-zero IDs
     */
    private boolean isValidTraceparent(String candidate) {
        if (candidate == null) {
            return false;
        }
        Matcher matcher = W3C_TRACEPARENT.matcher(candidate.trim());
        if (!matcher.matches()) {
            return false;
        }
        String traceId = matcher.group(1);
        String parentId = matcher.group(2);
        return !ZERO_TRACE_ID.equals(traceId) && !ZERO_PARENT_ID.equals(parentId);
    }

    /**
     * Resolves incoming request ID or generates a random UUID string.
     * @return correlation request identifier
     */
    private String resolveRequestId() {
        String requestId = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest incoming = attributes.getRequest();
            requestId = incoming.getHeader(IdentityHeaders.REQUEST_ID);
        }
        if (requestId == null || requestId.isBlank()) {
            requestId = MDC.get("requestId");
        }
        if (requestId != null && !requestId.isBlank()) {
            return requestId.trim();
        }
        return UUID.randomUUID().toString();
    }

    /**
     * Generates a valid W3C Trace Context traceparent string with random bytes.
     * @return random non-zero W3C traceparent
     */
    private String generateTraceparent() {
        byte[] traceId = new byte[TRACE_ID_BYTES];
        byte[] parentId = new byte[PARENT_ID_BYTES];
        ThreadLocalRandom.current().nextBytes(traceId);
        ThreadLocalRandom.current().nextBytes(parentId);
        return generateTraceparent(traceId, parentId);
    }

    /**
     * Formats a W3C Trace Context traceparent string, ensuring IDs are non-zero.
     * @param traceId 16-byte trace identifier
     * @param parentId 8-byte parent identifier
     * @return formatted W3C traceparent
     */
    String generateTraceparent(byte[] traceId, byte[] parentId) {
        if (isAllZero(traceId)) {
            traceId[traceId.length - 1] = 1;
        }
        if (isAllZero(parentId)) {
            parentId[parentId.length - 1] = 1;
        }
        HexFormat hex = HexFormat.of();
        return "00-" + hex.formatHex(traceId) + "-" + hex.formatHex(parentId) + "-01";
    }

    /**
     * Checks if all bytes in the given array are zero.
     * @param bytes byte array to check
     * @return true if every byte is zero
     */
    boolean isAllZero(byte[] bytes) {
        for (byte b : bytes) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }
}

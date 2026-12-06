package ar.edu.utn.frc.tup.p4.services.outbox;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Writes course Kafka events to the transactional outbox. */
@SuppressWarnings({"PMD.GodClass", "PMD.CognitiveComplexity"})
@Service
public final class OutboxEventPublisher {

    /** Pattern for a valid W3C version-00 traceparent header. */
    private static final Pattern W3C_TRACEPARENT =
            Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}$");

    /** Bytes in a W3C trace identifier. */
    private static final int TRACE_ID_BYTES = 16;

    /** Bytes in a W3C parent identifier. */
    private static final int PARENT_ID_BYTES = 8;

    /** Hexadecimal characters in a W3C trace identifier. */
    private static final int TRACE_ID_HEX_LENGTH = 32;

    /** Hexadecimal characters in a W3C parent identifier. */
    private static final int PARENT_ID_HEX_LENGTH = 16;

    /** Durable writer of serialized outbox records. */
    private final OutboxEventEnqueuer enqueuer;
    /** Integration topic configuration. */
    private final KafkaIntegrationProperties properties;
    /** Serializer of the platform Kafka event contract. */
    private final KafkaEventWire wire;
    /** Database access used to resolve the owning organization. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the event publisher that writes to the transactional outbox.
     * @param eventEnqueuer durable outbox writer
     * @param integrationProperties Kafka topic configuration
     * @param eventWire serializer of platform events
     * @param database database used to resolve event ownership
     */
    public OutboxEventPublisher(OutboxEventEnqueuer eventEnqueuer,
                                KafkaIntegrationProperties integrationProperties,
                                KafkaEventWire eventWire,
                                JdbcTemplate database) {
        this.enqueuer = Objects.requireNonNull(eventEnqueuer);
        this.properties = Objects.requireNonNull(integrationProperties);
        this.wire = Objects.requireNonNull(eventWire);
        this.jdbcTemplate = Objects.requireNonNull(database);
    }

    /**
     * Enqueues a course-domain event.
     * @param messageKey Kafka partitioning key
     * @param event event envelope to enqueue
     * @return completed future after durable enqueueing
     */
    public CompletableFuture<Void> publish(String messageKey, EventEnvelope<?> event) {
        return publishTo(properties.getCourseEventsTopic(), messageKey, event);
    }

    /**
     * Enqueues an organization-scoped event to an explicit topic.
     * @param topic destination topic
     * @param messageKey Kafka partitioning key
     * @param event event envelope to enqueue
     * @return completed future after durable enqueueing
     */
    public CompletableFuture<Void> publishTo(String topic, String messageKey, EventEnvelope<?> event) {
        EventEnvelope<?> scopedEvent = scoped(event);
        enqueue(topic, messageKey, scopedEvent);
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Enqueues a platform-wide event that has no organization.
     * @param topic destination topic
     * @param messageKey Kafka partitioning key
     * @param event global event envelope to enqueue
     * @return completed future after durable enqueueing
     */
    public CompletableFuture<Void> publishGlobalTo(String topic, String messageKey, EventEnvelope<?> event) {
        if (event.organizationId() != null) {
            throw new IllegalArgumentException("A global event must not carry an organization");
        }
        enqueue(topic, messageKey, event);
        return CompletableFuture.completedFuture(null);
    }

    private void enqueue(String topic, String messageKey, EventEnvelope<?> event) {
        UUID eventId = event.eventId() != null ? event.eventId() : UUID.randomUUID();
        enqueuer.enqueue(new OutboxEnvelope(eventId, topic, messageKey, wire.serialize(event), headers(event, eventId)));
    }

    private EventEnvelope<?> scoped(EventEnvelope<?> event) {
        UUID organizationId = resourceOrganization(event);
        if (organizationId == null) {
            // A cohort may have been persisted by JPA but not flushed yet when its
            // domain event is dispatched. The authenticated request organization
            // is authoritative for that in-flight creation transaction.
            organizationId = OrganizationScope.current();
        }
        if (organizationId == null) {
            throw new IllegalStateException("Event " + event.eventType()
                    + " has no persisted organization to publish under");
        }
        if (event.organizationId() != null && !event.organizationId().equals(organizationId)) {
            throw new IllegalStateException("Event " + event.eventType()
                    + " organization_id does not match its persisted resource");
        }
        OrganizationScope.requireVisible(organizationId);
        return event.forOrganization(organizationId);
    }

    private UUID resourceOrganization(EventEnvelope<?> event) {
        try {
            JsonNode payload = wire.readEnvelope(wire.serialize(event)).payload();
            String raw = findIdentifier(payload, "course_cohort_id");
            if (raw == null) {
                raw = findIdentifier(payload, "correlation_id");
            }
            if (raw == null) {
                raw = findIdentifier(payload, "course_id");
            }
            if (raw != null) {
                var organizations = jdbcTemplate.query("SELECT b.organization_id FROM course_cohort c "
                                + "JOIN course_base b ON b.id = c.course_base_id WHERE c.id = ?",
                        (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class), UUID.fromString(raw));
                if (!organizations.isEmpty()) {
                    return organizations.getFirst();
                }
            }
            raw = findIdentifier(payload, "course_base_id");
            if (raw == null) {
                return null;
            }
            return jdbcTemplate.queryForObject("SELECT organization_id FROM course_base WHERE id = ?",
                    UUID.class, UUID.fromString(raw));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid event payload", exception);
        } catch (EmptyResultDataAccessException exception) {
            return null;
        }
    }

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

    private Map<String, byte[]> headers(EventEnvelope<?> event, UUID eventId) {
        Map<String, byte[]> headers = new LinkedHashMap<>();
        headers.put("eventId", eventId.toString().getBytes(StandardCharsets.UTF_8));
        headers.put("eventType", Objects.requireNonNullElse(event.eventType(), "").getBytes(StandardCharsets.UTF_8));
        if (event.organizationId() != null) {
            headers.put("organization_id", event.organizationId().toString().getBytes(StandardCharsets.UTF_8));
        }
        headers.put("X-Request-Id", requestId().getBytes(StandardCharsets.UTF_8));
        headers.put("traceparent", traceparent().getBytes(StandardCharsets.UTF_8));
        return headers;
    }

    private String requestId() {
        String requestId = request() == null ? null : request().getHeader(IdentityHeaders.REQUEST_ID);
        if (requestId == null || requestId.isBlank()) {
            requestId = MDC.get("requestId");
        }
        return requestId == null || requestId.isBlank() ? UUID.randomUUID().toString() : requestId.trim();
    }

    private String traceparent() {
        String traceparent = request() == null ? null : request().getHeader("traceparent");
        if (traceparent == null || traceparent.isBlank()) {
            traceparent = MDC.get("traceparent");
        }
        return validTraceparent(traceparent) ? traceparent.trim() : generatedTraceparent();
    }

    private HttpServletRequest request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest() : null;
    }

    private String generatedTraceparent() {
        byte[] traceId = new byte[TRACE_ID_BYTES];
        byte[] parentId = new byte[PARENT_ID_BYTES];
        ThreadLocalRandom.current().nextBytes(traceId);
        ThreadLocalRandom.current().nextBytes(parentId);
        if (allZero(traceId)) {
            traceId[traceId.length - 1] = 1;
        }
        if (allZero(parentId)) {
            parentId[parentId.length - 1] = 1;
        }
        HexFormat hex = HexFormat.of();
        return "00-" + hex.formatHex(traceId) + "-" + hex.formatHex(parentId) + "-01";
    }

    private boolean validTraceparent(String candidate) {
        if (candidate == null) {
            return false;
        }
        Matcher matcher = W3C_TRACEPARENT.matcher(candidate.trim());
        return matcher.matches() && !"0".repeat(TRACE_ID_HEX_LENGTH).equals(matcher.group(1))
                && !"0".repeat(PARENT_ID_HEX_LENGTH).equals(matcher.group(2));
    }

    private boolean allZero(byte[] value) {
        for (byte current : value) {
            if (current != 0) {
                return false;
            }
        }
        return true;
    }
}

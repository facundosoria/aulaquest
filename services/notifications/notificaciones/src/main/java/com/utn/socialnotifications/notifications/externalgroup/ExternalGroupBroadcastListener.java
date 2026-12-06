package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes one professor broadcast and posts it to the course group.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@Profile("kafka")
public class ExternalGroupBroadcastListener {

    /** Event type published by chat. */
    static final String EVENT_TYPE = "EXTERNAL_GROUP_BROADCAST";

    /** Own consumer group, so the bell consumer still sees every chat message. */
    static final String GROUP_ID = "tpi-notifications-chat-external-broadcast";

    /** Supported contract version. */
    private static final int VERSION = 1;

    /** Envelope type. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE =
            new TypeReference<>() { };

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalGroupBroadcastListener.class);

    /** JSON parser. */
    private final ObjectMapper mapper;

    /** Idempotency store of this consumer only. */
    private final CourseExternalBroadcastRepository sent;

    /** Course group posts. */
    private final ExternalGroupBroadcaster broadcaster;

    /** Chat course projection, the source of truth for the organization that owns a course. */
    private final CourseProjectionRepository courses;

    /**
     * Creates the listener.
     *
     * @param objectMapper JSON parser.
     * @param broadcasts idempotency store of this consumer.
     * @param groupBroadcaster course group posts.
     * @param courseProjections chat course projection, which fixes the organization of each course.
     */
    public ExternalGroupBroadcastListener(final ObjectMapper objectMapper,
                                          final CourseExternalBroadcastRepository broadcasts,
                                          final ExternalGroupBroadcaster groupBroadcaster,
                                          final CourseProjectionRepository courseProjections) {
        this.mapper = objectMapper;
        this.sent = broadcasts;
        this.broadcaster = groupBroadcaster;
        this.courses = courseProjections;
    }

    /**
     * Handles one chat-bus message. Other event types are acknowledged and ignored.
     *
     * @param raw payload.
     * @param acknowledgment Kafka ack.
     */
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.chat-events:chat.events}",
            groupId = "${app.kafka.consumer.notifications.chat-external-group:tpi-notifications-chat-external-broadcast}",
            containerFactory = "externalGroupListenerContainerFactory")
    public void onEvent(final String raw, final Acknowledgment acknowledgment) {
        if (raw == null || raw.isBlank()) {
            acknowledgment.acknowledge();
            return;
        }
        EventEnvelope<JsonNode> envelope = read(raw);
        if (envelope == null || !EVENT_TYPE.equals(envelope.eventType())
                || envelope.eventVersion() == null || envelope.eventVersion() != VERSION) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventId() != null && alreadySent(envelope.eventId())) {
            acknowledgment.acknowledge();
            return;
        }
        JsonNode payload = envelope.payload();
        UUID courseId = uuid(payload, "course_id");
        if (!belongsToCourseOrganization(envelope, courseId)) {
            acknowledgment.acknowledge();
            return;
        }
        String body = payload == null ? null : payload.path("body").asText(null);
        boolean telegram = wants(payload, "TELEGRAM");
        boolean discord = wants(payload, "DISCORD");
        if (!broadcaster.publish(envelope.eventId(), courseId, body, telegram, discord)) {
            throw new ExternalDeliveryPending();
        }
        if (envelope.eventId() != null) {
            sent.save(new CourseExternalBroadcast(envelope.eventId(), Instant.now()));
        }
        acknowledgment.acknowledge();
    }

    /**
     * Accepts the broadcast only when the event's organization owns the course, so one organization
     * can never post into the Telegram or Discord group of another organization's course.
     *
     * @param envelope broadcast event.
     * @param courseId course the broadcast targets.
     * @return true when the broadcast may be published.
     */
    private boolean belongsToCourseOrganization(final EventEnvelope<JsonNode> envelope, final UUID courseId) {
        UUID organizationId = EventOrganization.require(envelope.organizationId());
        boolean owned = courseId == null || courses.findById(courseId)
                .map(course -> course.getOrganizationId().equals(organizationId))
                .orElse(true);
        if (!owned) {
            LOGGER.warn("Dropping external-group event {}: organization {} does not own course {}",
                    envelope.eventId(), organizationId, courseId);
        }
        return owned;
    }

    private boolean alreadySent(final UUID eventId) {
        CourseExternalBroadcastId key = new CourseExternalBroadcastId(eventId, CourseExternalBroadcast.CONSUMER);
        return sent.existsById(key);
    }

    private EventEnvelope<JsonNode> read(final String raw) {
        try {
            return mapper.readValue(raw, ENVELOPE);
        } catch (JsonProcessingException ex) {
            LOGGER.warn("Ignoring an external-group event that is not JSON");
            return null;
        }
    }

    private static boolean wants(final JsonNode payload, final String channel) {
        if (payload == null || !payload.path("channels").isArray()) {
            return false;
        }
        for (JsonNode node : payload.path("channels")) {
            if (channel.equals(node.asText("").toUpperCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads one identifier. The bus writes course_id.
     *
     * @param payload event body.
     * @param field field name.
     * @return the identifier, or null when the field does not hold one.
     */
    private static UUID uuid(final JsonNode payload, final String field) {
        if (payload == null) {
            return null;
        }
        try {
            String raw = payload.path(field).asText(null);
            return raw == null ? null : UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}

package com.utn.socialnotifications.notifications.invalidation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.notifications.stream.NotificationStreamDispatcher;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import java.time.Clock;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Turns attempt events on {@code challenges.events} into {@code RESOURCE_CHANGED}
 * stream signals for active non-student cohort members.
 */
@Component
@Profile("kafka")
public class CourseAttemptsInvalidationListener {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseAttemptsInvalidationListener.class);

    /** Attempt-related event types that trigger a table refresh. */
    private static final Set<String> HANDLED_EVENT_TYPES = Set.of(
            "ATTEMPT_STATUS_CHANGED",
            "CHALLENGE_COMPLETED",
            "CHALLENGE_ABORTED",
            "ATTEMPT_EXPIRED",
            "CHALLENGE_REVERSED",
            "CHALLENGE_RESULT_RECTIFIED"
    );

    /** Resource identifier emitted in {@code RESOURCE_CHANGED} payloads. */
    private static final String RESOURCE_COURSE_ATTEMPTS = "course-attempts";

    /** Envelope field carrying the event identifier. */
    private static final String EVENT_ID_FIELD = "event_id";

    /** Envelope field carrying the event type. */
    private static final String EVENT_TYPE_FIELD = "event_type";

    /** Envelope field carrying the organization identifier. */
    private static final String ORGANIZATION_ID_FIELD = "organization_id";

    /** Envelope field carrying the event payload object. */
    private static final String PAYLOAD_FIELD = "payload";

    /** Engine payload field carrying the cohort identifier. */
    private static final String ID_COURSE_FIELD = "id_course";

    /** Engine payload and scope field carrying the challenge identifier. */
    private static final String CHALLENGE_ID_FIELD = "challenge_id";

    /** Stream payload field naming the invalidated resource. */
    private static final String RESOURCE_KEY = "resource";

    /** Stream payload field holding the invalidation scope. */
    private static final String SCOPE_KEY = "scope";

    /** Scope field carrying the cohort identifier. */
    private static final String SCOPE_COURSE_ID_KEY = "course_id";

    /** Course projection lookup used to verify organization ownership. */
    private final CourseProjectionRepository courseProjectionRepository;

    /** Course membership lookup used to resolve active cohort staff. */
    private final CourseMembershipProjectionRepository courseMembershipProjectionRepository;

    /** Shared stream dispatcher for SSE, WebSocket, and Redis fanout. */
    private final NotificationStreamDispatcher dispatcher;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Clock for emitted event timestamps. */
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param courses course projection repository.
     * @param memberships course membership projection repository.
     * @param streamDispatcher shared stream dispatcher.
     * @param mapper JSON mapper.
     * @param serviceClock clock for event timestamps.
     */
    public CourseAttemptsInvalidationListener(final CourseProjectionRepository courses,
                                              final CourseMembershipProjectionRepository memberships,
                                              final NotificationStreamDispatcher streamDispatcher,
                                              final ObjectMapper mapper,
                                              final Clock serviceClock) {
        this.courseProjectionRepository = courses;
        this.courseMembershipProjectionRepository = memberships;
        this.dispatcher = streamDispatcher;
        this.objectMapper = mapper;
        this.clock = serviceClock;
    }

    /**
     * Consumes one challenge event and pushes a refresh signal to cohort staff.
     * Always acknowledges and never throws.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment Kafka manual acknowledgment.
     */
    @KafkaListener(topics = "${app.kafka.topics.challenges-results}",
            groupId = "${app.kafka.consumer.system.invalidation-group:tpi-notifications-invalidation-challenges}")
    public void onChallengeEvent(final String payload, final Acknowledgment acknowledgment) {
        try {
            process(payload);
        } catch (JsonProcessingException ex) {
            LOGGER.debug("Dropping challenge invalidation event: malformed JSON");
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not push course attempts invalidation", ex);
        } finally {
            acknowledgment.acknowledge();
        }
    }

    /**
     * Parses, validates, and dispatches one invalidation event.
     *
     * @param payload raw JSON envelope.
     * @throws JsonProcessingException when the payload is not valid JSON.
     */
    private void process(final String payload) throws JsonProcessingException {
        if (payload == null || payload.isBlank()) {
            LOGGER.debug("Dropping challenge invalidation event: empty payload");
            return;
        }
        JsonNode root = objectMapper.readTree(payload);
        if (root == null || !root.isObject()) {
            LOGGER.debug("Dropping challenge invalidation event: root is not a JSON object");
            return;
        }
        String eventId = textOrNull(root, EVENT_ID_FIELD);
        String eventType = textOrNull(root, EVENT_TYPE_FIELD);
        if (eventType == null || !HANDLED_EVENT_TYPES.contains(eventType)) {
            LOGGER.debug("Ignoring challenge event {} with non-attempt type {}", eventId, eventType);
            return;
        }
        UUID organizationId = parseUuid(textOrNull(root, ORGANIZATION_ID_FIELD));
        if (organizationId == null) {
            LOGGER.debug("Dropping challenge event {}: missing or invalid organization_id", eventId);
            return;
        }
        JsonNode eventPayload = root.get(PAYLOAD_FIELD);
        if (eventPayload == null || !eventPayload.isObject()) {
            LOGGER.debug("Dropping challenge event {}: missing payload object", eventId);
            return;
        }
        UUID courseId = parseUuid(textOrNull(eventPayload, ID_COURSE_FIELD));
        if (courseId == null) {
            LOGGER.debug("Dropping challenge event {}: missing or invalid id_course", eventId);
            return;
        }
        Optional<CourseProjection> course = courseProjectionRepository.findById(courseId);
        if (course.isEmpty()) {
            LOGGER.debug("Dropping challenge event {}: unknown course {}", eventId, courseId);
            return;
        }
        if (!organizationId.equals(course.get().getOrganizationId())) {
            LOGGER.debug("Dropping challenge event {}: course {} does not belong to organization {}",
                    eventId, courseId, organizationId);
            return;
        }
        UUID challengeId = parseUuid(textOrNull(eventPayload, CHALLENGE_ID_FIELD));
        NotificationStreamEvent event = buildEvent(courseId, challengeId);
        List<CourseMembershipProjection> members = courseMembershipProjectionRepository.findByCourseIdAndActiveTrue(courseId);
        for (CourseMembershipProjection member : members) {
            if (member.getRole() != ParticipantRole.STUDENT && member.getUserId() != null) {
                try {
                    dispatcher.dispatch(organizationId, member.getUserId(), event);
                } catch (RuntimeException ex) {
                    LOGGER.warn("Could not push course attempts invalidation to user {}", member.getUserId(), ex);
                }
            }
        }
    }

    /**
     * Builds the {@code RESOURCE_CHANGED} stream event payload.
     *
     * @param courseId cohort identifier.
     * @param challengeId optional challenge identifier.
     * @return immutable stream event.
     */
    private NotificationStreamEvent buildEvent(final UUID courseId, final UUID challengeId) {
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put(SCOPE_COURSE_ID_KEY, courseId.toString());
        if (challengeId != null) {
            scope.put(CHALLENGE_ID_FIELD, challengeId.toString());
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put(RESOURCE_KEY, RESOURCE_COURSE_ATTEMPTS);
        data.put(SCOPE_KEY, Collections.unmodifiableMap(scope));
        return new NotificationStreamEvent(
                NotificationStreamEventType.RESOURCE_CHANGED,
                clock.instant(),
                0L,
                null,
                Collections.unmodifiableMap(data));
    }

    /**
     * Extracts a non-blank text field from a JSON object node.
     *
     * @param node JSON object node.
     * @param fieldName field name to read.
     * @return trimmed text value, or null when absent, non-textual, or blank.
     */
    private static String textOrNull(final JsonNode node, final String fieldName) {
        JsonNode value = node.get(fieldName);
        if (value == null || value.isNull() || !value.isTextual()) {
            return null;
        }
        String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * Parses a UUID string, treating absent or malformed values as missing.
     *
     * @param value candidate UUID string.
     * @return parsed UUID, or null.
     */
    private static UUID parseUuid(final String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}

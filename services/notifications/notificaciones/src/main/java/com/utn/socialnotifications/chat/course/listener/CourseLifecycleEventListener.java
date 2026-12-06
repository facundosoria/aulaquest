package com.utn.socialnotifications.chat.course.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.exception.CorruptCourseEventException;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.model.CourseStatusNormalizer;
import com.utn.socialnotifications.chat.course.service.CourseProjectionWriter;
import com.utn.socialnotifications.chat.retention.service.RetentionStartService;
import com.utn.socialnotifications.common.security.EventOrganization;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Keeps the local course projection in step with the courses domain (HU3/12, T04).
 *
 * <p>Runs under its own consumer group, so projecting neither depends on nor interferes with the
 * other consumers of {@code courses.events}. Only version 1 of the envelope is processed; a record
 * whose contract is broken is not swallowed: the exception escapes and the poller's error handler
 * sends it to the dead letter topic, while an event this projection has nothing to do with is
 * acknowledged and skipped.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.UnusedPrivateField", "unused"})
public class CourseLifecycleEventListener {

    /** Consumer group of the projection, dedicated to the chat module's own copy. */
    public static final String GROUP_ID = "tpi-notifications-chat-courses";

    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Envelope field carrying the event identifier. */
    private static final String EVENT_ID = "event_id";

    /** Envelope field naming the organization the event belongs to. */
    private static final String ORGANIZATION_ID = "organization_id";

    /** Envelope field carrying the event type. */
    private static final String EVENT_TYPE = "event_type";

    /** Envelope field carrying the contract version. */
    private static final String EVENT_VERSION = "event_version";

    /** Envelope field carrying the event time. */
    private static final String TIMESTAMP = "timestamp";

    /** Envelope field carrying the event body. */
    private static final String PAYLOAD = "payload";

    /** Fields that may carry the parent or base course identifier. */
    private static final String[] PARENT_COURSE_FIELDS = {
        "parent_course_id", "base_course_id", "subject_id", "materia_id"
    };

    /** Fields that may carry the visible cohort or commission name. */
    private static final String[] COHORT_NAME_FIELDS = {
        "cohort_name", "commission_name", "group_name", "cohort", "commission", "comision", "grupo"
    };


    /** Payload field carrying the cohort, the unit of the courses domain. */
    private static final String COURSE_COHORT_ID = "course_cohort_id";

    /** Payload field carrying the base course, accepted as a fallback for the cohort. */
    private static final String COURSE_ID = "course_id";

    /** Payload field carrying a normalized state. */
    private static final String STATUS = "status";

    /** Payload field carrying the student of an enrollment. */
    private static final String STUDENT_ID = "student_id";

    /** Payload field carrying the professor of an assignment. */
    private static final String PROFESSOR_ID = "professor_id";

    /** Payload field carrying the user, accepted as a fallback for either role. */
    private static final String USER_ID = "user_id";

    /** Payload field carrying the assignment role. */
    private static final String ROLE = "role";

    /** Assignment role of a professor who teaches the cohort with read-only access in Courses. */
    private static final String PROFESSOR_READ_ONLY = "PROFESSOR_READ_ONLY";

    /** Course started. */
    private static final String COHORT_ACTIVATED = "COURSE_COHORT_ACTIVATED";

    /** Course finished. */
    private static final String COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /** Course turned off. */
    private static final String COHORT_DISABLED = "COURSE_COHORT_DISABLED";

    /** Alternative name of a course turned off. */
    private static final String COHORT_DEACTIVATED = "COURSE_COHORT_DEACTIVATED";

    /** Generic state change, whose state comes in the payload. */
    private static final String COHORT_STATUS_CHANGED = "COURSE_COHORT_STATUS_CHANGED";

    /** A student joined. */
    private static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** A student left, under any of the names the domain uses. */
    private static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /** A student was dropped. */
    private static final String STUDENT_DROPPED = "STUDENT_DROPPED";

    /** A student was disenrolled. */
    private static final String STUDENT_DISENROLLED = "STUDENT_DISENROLLED";

    /** A professor was assigned. */
    private static final String PROFESSOR_ASSIGNED = "PROFESSOR_ASSIGNED";

    /** A professor stopped teaching. */
    private static final String PROFESSOR_UNASSIGNED = "PROFESSOR_UNASSIGNED";

    /** A professor was removed. */
    private static final String PROFESSOR_REMOVED = "PROFESSOR_REMOVED";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseLifecycleEventListener.class);

    /** Projection writes. */
    private final CourseProjectionWriter writer;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Name of the still-unpublished DRAFT cohort event, read from configuration. */
    private final String draftEvent;

    /**
     * Optional retention starter kept for wiring. PAL product does not start a retention clock
     * when a course is archived; the field is unused on purpose.
     */
    private final RetentionStartService retentionService;

    /**
     * Creates the listener with retention handling.
     *
     * @param projectionWriter projection writes.
     * @param mapper JSON mapper.
     * @param draftCohortEvent configured name of the DRAFT cohort event.
     * @param retentionStartService retention start service for archived courses.
     */
    @Autowired
    public CourseLifecycleEventListener(final CourseProjectionWriter projectionWriter,
                                        final ObjectMapper mapper,
                                        @Value("${app.chat.course.draft-event:COURSE_COHORT_CREATED}")
                                        final String draftCohortEvent,
                                        final RetentionStartService retentionStartService) {
        this.writer = projectionWriter;
        this.objectMapper = mapper;
        this.draftEvent = draftCohortEvent;
        this.retentionService = retentionStartService;
    }

    /**
     * Creates the listener for tests that do not need retention.
     *
     * @param projectionWriter projection writes.
     * @param mapper JSON mapper.
     * @param draftCohortEvent configured name of the DRAFT cohort event.
     */
    public CourseLifecycleEventListener(final CourseProjectionWriter projectionWriter,
                                        final ObjectMapper mapper,
                                        final String draftCohortEvent) {
        this(projectionWriter, mapper, draftCohortEvent, null);
    }

    /**
     * Consumes one courses.lifecycle event and refreshes the projection.
     *
     * @param payload JSON event envelope.
     * @param acknowledgment Kafka manual acknowledgement.
     */
    @KafkaListener(
            topics = "${app.kafka.topics.courses-lifecycle}",
            groupId = "${app.kafka.consumer.chat.courses-group:tpi-notifications-chat-courses}")
    public void onCourseEvent(final String payload, final Acknowledgment acknowledgment) {
        final JsonNode root = readTree(payload);
        if (!hasSupportedVersion(root)) {
            LOGGER.warn("Skipping course event with an unsupported envelope version");
            acknowledgment.acknowledge();
            return;
        }
        final UUID eventId = requireUuid(root, EVENT_ID);
        final String eventType = root.path(EVENT_TYPE).asText(null);
        if (eventType == null || eventType.isBlank()) {
            throw new CorruptCourseEventException("event_type is missing");
        }
        final UUID organizationId = EventOrganization.require(uuid(root, ORGANIZATION_ID));
        final Instant occurredAt = occurredAt(root);
        final JsonNode body = root.path(PAYLOAD);
        final EventScope scope = new EventScope(eventId, organizationId, occurredAt);
        if (!handleCourseState(scope, eventType, body)) {
            handleMembership(scope, eventType, body);
        }
        acknowledgment.acknowledge();
    }

    /**
     * Applies the events that change the state of a course.
     *
     * @param scope identity, organization and time of the event.
     * @param eventType event type.
     * @param body event body.
     * @return true when the event described a course state.
     */
    private boolean handleCourseState(final EventScope scope, final String eventType, final JsonNode body) {
        if (draftEvent.equals(eventType)) {
            projectCourse(scope, body, CourseStatus.DRAFT);
            return true;
        }
        final CourseStatus status = switch (eventType) {
            case COHORT_ACTIVATED -> CourseStatus.ACTIVE;
            case COHORT_ARCHIVED -> CourseStatus.ARCHIVED;
            case COHORT_DISABLED, COHORT_DEACTIVATED -> CourseStatus.DISABLED;
            case COHORT_STATUS_CHANGED -> normalizedStatus(body);
            default -> null;
        };
        if (status == null) {
            return false;
        }
        projectCourse(scope, body, status);
        return true;
    }

    /**
     * Applies the events that change who belongs to a course.
     *
     * @param scope identity, organization and time of the event.
     * @param eventType event type.
     * @param body event body.
     */
    private void handleMembership(final EventScope scope, final String eventType, final JsonNode body) {
        switch (eventType) {
            case STUDENT_ENROLLED -> projectMembership(scope, body, STUDENT_ID, ParticipantRole.STUDENT, true);
            case STUDENT_UNENROLLED, STUDENT_DROPPED, STUDENT_DISENROLLED ->
                    projectMembership(scope, body, STUDENT_ID, ParticipantRole.STUDENT, false);
            case PROFESSOR_ASSIGNED -> projectAssignment(scope, body);
            case PROFESSOR_UNASSIGNED, PROFESSOR_REMOVED ->
                    projectMembership(scope, body, PROFESSOR_ID, ParticipantRole.PROFESSOR, false);
            default -> LOGGER.debug("Course event '{}' carries nothing for the projection", eventType);
        }
    }

    /**
     * Projects a professor assignment. A titular and a read-only professor both teach the cohort, so
     * both count for the chat; any other role (for example a GESTOR) is ignored.
     *
     * @param scope identity, organization and time of the event.
     * @param body event body.
     */
    private void projectAssignment(final EventScope scope, final JsonNode body) {
        final String role = body.path(ROLE).asText(null);
        if (role != null && !isProfessorRole(role.trim())) {
            LOGGER.debug("Ignoring assignment with role '{}'", role);
            return;
        }
        projectMembership(scope, body, PROFESSOR_ID, ParticipantRole.PROFESSOR, true);
    }

    /**
     * Answers whether an assignment role teaches the cohort for the chat.
     *
     * @param role assignment role, already trimmed.
     * @return true for a titular or a read-only professor.
     */
    private static boolean isProfessorRole(final String role) {
        return ParticipantRole.PROFESSOR.name().equalsIgnoreCase(role)
                || PROFESSOR_READ_ONLY.equalsIgnoreCase(role);
    }

    /**
     * Writes a course state.
     *
     * @param scope identity, organization and time of the event.
     * @param body event body.
     * @param status normalized state.
     */
    private void projectCourse(final EventScope scope, final JsonNode body, final CourseStatus status) {
        final UUID courseId = requireCourseId(body);
        final UUID parentCourseId = readParentCourseId(body, courseId);
        final String cohortName = readCohortName(body);
        if (parentCourseId != null || cohortName != null) {
            writer.applyCourseState(scope.eventId(), courseId, scope.organizationId(), status, scope.occurredAt(),
                    CourseDisplayName.read(body), parentCourseId, cohortName);
        } else {
            writer.applyCourseState(scope.eventId(), courseId, scope.organizationId(), status, scope.occurredAt(),
                    CourseDisplayName.read(body));
        }
        // PAL: academic chat has no retention start. The course group stays, without a 5-year clock.
    }

    /**
     * Writes a membership.
     *
     * @param scope identity, organization and time of the event.
     * @param body event body.
     * @param idField payload field that names the user for this event.
     * @param role role in the course.
     * @param active true for a join, false for a leave.
     */
    private void projectMembership(final EventScope scope, final JsonNode body, final String idField,
                                   final ParticipantRole role, final boolean active) {
        writer.applyMembership(scope.eventId(), requireCourseId(body), scope.organizationId(),
                requireUserId(body, idField), role, active, scope.occurredAt());
    }

    /**
     * Facts of the envelope every projection write needs.
     *
     * @param eventId event identifier.
     * @param organizationId organization the event belongs to.
     * @param occurredAt event timestamp.
     */
    private record EventScope(UUID eventId, UUID organizationId, Instant occurredAt) {
    }

    /**
     * Normalizes the state carried in the body of a generic state change.
     *
     * @param body event body.
     * @return the normalized state.
     * @throws CorruptCourseEventException when the body carries no state.
     */
    private CourseStatus normalizedStatus(final JsonNode body) {
        final String raw = body.path(STATUS).asText(null);
        if (raw == null || raw.isBlank()) {
            throw new CorruptCourseEventException("status is missing on a state-change event");
        }
        return CourseStatusNormalizer.normalize(raw);
    }

    /**
     * Reads the course (cohort) identifier, falling back to the base course.
     *
     * @param body event body.
     * @return the course identifier.
     * @throws CorruptCourseEventException when neither field is present.
     */
    private UUID requireCourseId(final JsonNode body) {
        UUID courseId = uuid(body, COURSE_COHORT_ID);
        if (courseId == null) {
            courseId = uuid(body, COURSE_ID);
        }
        if (courseId == null) {
            throw new CorruptCourseEventException("course_cohort_id is missing");
        }
        return courseId;
    }

    /**
     * Reads the user identifier of a membership event.
     *
     * @param body event body.
     * @param idField field that names the user for this event.
     * @return the user identifier.
     * @throws CorruptCourseEventException when neither the specific nor the generic field is present.
     */
    private UUID requireUserId(final JsonNode body, final String idField) {
        UUID userId = uuid(body, idField);
        if (userId == null) {
            userId = uuid(body, USER_ID);
        }
        if (userId == null) {
            throw new CorruptCourseEventException("the membership event carries no user identifier");
        }
        return userId;
    }

    /**
     * Reads a required identifier from a node.
     *
     * @param node source node.
     * @param field field name.
     * @return the identifier.
     * @throws CorruptCourseEventException when it is absent or malformed.
     */
    private UUID requireUuid(final JsonNode node, final String field) {
        final UUID value = uuid(node, field);
        if (value == null) {
            throw new CorruptCourseEventException(field + " is missing or malformed");
        }
        return value;
    }

    /**
     * Reads a UUID field, tolerating absent or malformed values.
     *
     * @param node source node.
     * @param field field name.
     * @return the identifier, or null when absent or invalid.
     */
    private UUID uuid(final JsonNode node, final String field) {
        final String value = node.path(field).asText(null);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Field '{}' is not a valid UUID: {}", field, value);
            return null;
        }
    }

    /**
     * Reads the event time, defaulting to now when absent.
     *
     * @param root envelope.
     * @return the event instant.
     */
    private Instant occurredAt(final JsonNode root) {
        final String value = root.path(TIMESTAMP).asText(null);
        if (value == null || value.isBlank()) {
            return Instant.now();
        }
        try {
            return Instant.parse(value);
        } catch (java.time.format.DateTimeParseException exception) {
            LOGGER.warn("Event timestamp is not a valid instant: {}", value);
            return Instant.now();
        }
    }

    /**
     * Answers whether the envelope declares the supported version.
     *
     * @param root envelope.
     * @return true when it is version 1.
     */
    private boolean hasSupportedVersion(final JsonNode root) {
        final JsonNode version = root.path(EVENT_VERSION);
        return version.isInt() && version.asInt() == SUPPORTED_EVENT_VERSION;
    }

    /**
     * Parses the envelope.
     *
     * @param payload raw JSON.
     * @return the parsed envelope.
     * @throws CorruptCourseEventException when the payload is not JSON.
     */
    private JsonNode readTree(final String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (JacksonException exception) {
            throw new CorruptCourseEventException("Malformed course event payload", exception);
        }
    }

    /**
     * Reads the parent course identifier when distinct from the cohort identifier.
     *
     * @param body event body.
     * @param cohortId resolved cohort identifier.
     * @return parent course identifier, or null.
     */
    private UUID readParentCourseId(final JsonNode body, final UUID cohortId) {
        if (body == null) {
            return null;
        }
        for (final String field : PARENT_COURSE_FIELDS) {
            final UUID candidate = uuid(body, field);
            if (candidate != null && !candidate.equals(cohortId)) {
                return candidate;
            }
        }
        final UUID courseId = uuid(body, COURSE_ID);
        if (courseId != null && !courseId.equals(cohortId)) {
            return courseId;
        }
        return null;
    }

    /**
     * Reads the cohort or commission name from the event body.
     *
     * @param body event body.
     * @return trimmed cohort/commission name, or null when absent.
     */
    private String readCohortName(final JsonNode body) {
        if (body == null) {
            return null;
        }
        for (final String field : COHORT_NAME_FIELDS) {
            final JsonNode node = body.get(field);
            if (node != null && !node.isNull() && !node.asText().isBlank()) {
                return node.asText().trim();
            }
        }
        return null;
    }
}

package com.utn.socialnotifications.chat.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.shared.kafka.ContractPayload;
import com.utn.socialnotifications.shared.kafka.FieldAliases;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Fills the chat roster from {@code courses.events}. Its consumer group is
 * its own, so projecting an enrollment does not steal the notification copy.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class CourseRosterListener {

    /** Consumer group of this projection. */
    public static final String GROUP_ID = "tpi-notifications-chat-roster";

    /** Only version 1 of the envelope is accepted. */
    private static final int SUPPORTED_VERSION = 1;

    /** Canonical course cohort id, plus accepted inbound aliases. */
    private static final FieldAliases COURSE_COHORT_ID_FIELD = new FieldAliases("course_cohort_id", "course_id",
            "courseCohortId", "courseId");

    /** Canonical student id, plus accepted inbound aliases. */
    private static final FieldAliases STUDENT_ID_FIELD = new FieldAliases("student_id", "user_id", "studentId",
            "userId");

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseRosterListener.class);

    /** Projection. */
    private final CourseRosterProjector projector;

    /** Contract reader. */
    private final ContractEventReader eventReader;

    /** Course projection, which fixes the organization that owns each course. */
    private final CourseProjectionService courses;

    /**
     * Creates the listener.
     *
     * @param courseRosterProjector projection.
     * @param reader contract reader.
     * @param courseProjections course projection, owner of the course-to-organization link.
     */
    public CourseRosterListener(final CourseRosterProjector courseRosterProjector, final ContractEventReader reader,
                                final CourseProjectionService courseProjections) {
        this.projector = courseRosterProjector;
        this.eventReader = reader;
        this.courses = courseProjections;
    }

    /**
     * Consumes one course event and always acknowledges it.
     *
     * @param payload JSON envelope.
     * @param acknowledgment Kafka ack.
     */
    // The rethrow is deliberate: the generic catch below skips bad events, but one without organization
    // must reach the Kafka error handler so it lands in the dead-letter topic.
    @SuppressWarnings("PMD.AvoidRethrowingException")
    @KafkaListener(
            topics = "${app.kafka.topics.courses-lifecycle}",
            groupId = "${app.kafka.consumer.chat.roster-group:tpi-notifications-chat-roster}")
    public void onCourseEvent(final String payload, final Acknowledgment acknowledgment) {
        try {
            project(payload);
        } catch (MissingEventOrganizationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            LOGGER.warn("Skipping course event that could not update the chat roster: {}",
                    ex.getClass().getSimpleName());
        }
        if (acknowledgment != null) {
            acknowledgment.acknowledge();
        }
    }

    private void project(final String payload) {
        final ContractEnvelope envelope = read(payload);
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_VERSION) {
            LOGGER.warn("Rejecting course event {} with unsupported version", envelope.eventType());
            return;
        }
        final ContractPayload body = envelope.payload();
        final UUID cohortId = body.uuid(COURSE_COHORT_ID_FIELD);
        if (cohortId == null) {
            return;
        }
        if (!belongsToCourseOrganization(envelope, cohortId)) {
            return;
        }
        projector.apply(envelope.eventId(), envelope.eventType(), cohortId, body.uuid(STUDENT_ID_FIELD));
    }

    /**
     * Accepts the event only when its organization is the one that owns the course, so a forged
     * event that names someone else's course cannot add students to its roster.
     *
     * @param envelope event envelope.
     * @param cohortId course the event refers to.
     * @return true when the event may be applied.
     */
    private boolean belongsToCourseOrganization(final ContractEnvelope envelope, final UUID cohortId) {
        final UUID organizationId = EventOrganization.require(envelope.organizationId());
        final boolean owned = courses.ownerOf(cohortId)
                .map(owner -> owner.equals(organizationId))
                .orElse(true);
        if (!owned) {
            LOGGER.warn("Dropping roster event {} for course {}: organization {} does not own it",
                    envelope.eventType(), cohortId, organizationId);
        }
        return owned;
    }

    private ContractEnvelope read(final String payload) {
        try {
            return eventReader.read(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Malformed course event payload", ex);
        }
    }
}

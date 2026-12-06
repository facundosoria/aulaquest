package com.utn.socialnotifications.chat.channel;

import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.service.ConversationService;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a projected course into its group channel (HU3/1, T01 and T03).
 *
 * <p>It reads the local projection, never the courses microservice: the state decides the channel
 * status and the roster decides the members. Provisioning and membership sync are the same pass, so
 * an enrollment or a leave that reaches the projection also reaches the channel.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseChannelProvisioningService {

    /** Local projection of courses and memberships. */
    private final CourseProjectionService projections;

    /** Group channels. */
    private final ConversationService conversations;

    /**
     * Creates the service.
     *
     * @param projectionService local projection queries.
     * @param conversationService group channel lifecycle.
     */
    public CourseChannelProvisioningService(final CourseProjectionService projectionService,
                                            final ConversationService conversationService) {
        this.projections = projectionService;
        this.conversations = conversationService;
    }

    /**
     * Makes the group channel of a course match its projected state and roster.
     *
     * <p>It opens its own transaction because it runs after the projection transaction has finished:
     * joining that one would leave its writes uncommitted and the channel would never appear.</p>
     *
     * @param courseId course (cohort) identifier.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void provision(final UUID courseId) {
        final CourseStatus status = projections.courseStatus(courseId);
        final CourseSnapshot snapshot = snapshotOf(courseId, status, projections.activeMembers(courseId));
        conversations.provisionCourseGroup(snapshot, status == CourseStatus.DRAFT,
                projections.organizationId(courseId));
    }

    /**
     * Tells whether the group channel of a course already holds exactly its projected roster, without
     * writing anything. It is the read-only twin of {@link #provision(UUID)}.
     *
     * @param courseId course (cohort) identifier.
     * @return false when the channel is missing or its active members differ from the roster.
     */
    @Transactional(readOnly = true)
    public boolean isInSync(final UUID courseId) {
        final CourseStatus status = projections.courseStatus(courseId);
        return conversations.courseGroupMatchesRoster(snapshotOf(courseId, status, projections.activeMembers(courseId)));
    }

    /**
     * Builds the course facts the channel policy needs.
     *
     * @param courseId course identifier.
     * @param status projected state.
     * @param members active memberships of the course.
     * @return the snapshot.
     */
    private CourseSnapshot snapshotOf(final UUID courseId, final CourseStatus status,
                                      final List<CourseMembershipProjection> members) {
        final Set<UUID> students = new HashSet<>();
        final Set<UUID> teachers = new HashSet<>();
        for (final CourseMembershipProjection membership : members) {
            if (membership.getRole() == ParticipantRole.PROFESSOR) {
                teachers.add(membership.getUserId());
            } else if (membership.getRole() == ParticipantRole.STUDENT) {
                students.add(membership.getUserId());
            }
        }
        return new CourseSnapshot(courseId, phaseOf(status), students, teachers);
    }

    /**
     * Maps the projected state to the phase the channel policy understands. A draft course is
     * provisioned as if active and then kept hidden on purpose.
     *
     * @param status projected state.
     * @return the matching phase.
     */
    private CoursePhase phaseOf(final CourseStatus status) {
        return switch (status) {
            case ARCHIVED -> CoursePhase.ARCHIVED;
            case DISABLED -> CoursePhase.INACTIVE;
            case ACTIVE, DRAFT -> CoursePhase.ACTIVE;
        };
    }
}

package com.utn.socialnotifications.chat.course.service;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.event.CourseProjectionChangedEvent;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProcessedEvent;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProcessedEventRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the local course projection. The only writer of the projection tables.
 *
 * <p>Consumption is idempotent by event identifier, and ordered by {@code updated_at}: an event
 * older than what is already stored is dropped, so a Kafka rebalance that redelivers an old batch
 * cannot roll the projection backwards. An unknown course is created, never discarded.</p>
 *
 * <p>On the first start of the consumer group it replays the whole topic history (the group's
 * offset is {@code earliest}). During that initial backfill the writer still fills the projection
 * but can stay silent, so it does not fire the change hook for courses that ended long ago. The
 * switch is {@code app.chat.course.backfill.silent} (HU3/12, T07).</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseProjectionWriter {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseProjectionWriter.class);

    /** Course states. */
    private final CourseProjectionRepository courseRepository;

    /** Memberships and roles. */
    private final CourseMembershipProjectionRepository membershipRepository;

    /** Already-consumed event identifiers. */
    private final CourseProcessedEventRepository processedEventRepository;

    /** Publisher of the internal change hook. */
    private final ApplicationEventPublisher events;

    /** True while the initial backfill runs: the projection is filled but the hook stays quiet. */
    private final boolean silentBackfill;

    /**
     * Creates the writer.
     *
     * @param courses course projection repository.
     * @param memberships membership projection repository.
     * @param processedEvents processed event repository.
     * @param publisher internal event publisher.
     * @param silent true to suppress the change hook during the initial backfill.
     */
    public CourseProjectionWriter(final CourseProjectionRepository courses,
                                  final CourseMembershipProjectionRepository memberships,
                                  final CourseProcessedEventRepository processedEvents,
                                  final ApplicationEventPublisher publisher,
                                  @Value("${app.chat.course.backfill.silent:false}") final boolean silent) {
        this.courseRepository = courses;
        this.membershipRepository = memberships;
        this.processedEventRepository = processedEvents;
        this.events = publisher;
        this.silentBackfill = silent;
    }

    /**
     * Applies a course state event.
     *
     * @param eventId identifier of the consumed event, for idempotency.
     * @param courseId affected course (cohort).
     * @param organizationId organization the event belongs to. A course never changes owner: an event
     *                       that names a different organization than the stored one is rejected.
     * @param status normalized state the event reports.
     * @param occurredAt event timestamp, the ordering token.
     * @return the stored projection, or empty when the event was a duplicate, stale or from another
     *         organization than the course's.
     */
    @Transactional
    public Optional<CourseProjection> applyCourseState(final UUID eventId, final UUID courseId,
                                                       final UUID organizationId,
                                                       final CourseStatus status, final Instant occurredAt) {
        return applyCourseState(eventId, courseId, organizationId, status, occurredAt, null);
    }

    /**
     * Applies a course state event and, when the event carries one, the visible name.
     *
     * @param eventId identifier of the consumed event, for idempotency.
     * @param courseId affected course (cohort).
     * @param organizationId organization the event belongs to.
     * @param status normalized state the event reports.
     * @param occurredAt event timestamp, the ordering token.
     * @param displayName visible name; null when the event did not carry one.
     * @return the stored projection, or empty when the event was a duplicate, stale, or foreign.
     */
    @Transactional
    public Optional<CourseProjection> applyCourseState(final UUID eventId, final UUID courseId,
                                                       final UUID organizationId, final CourseStatus status,
                                                       final Instant occurredAt, final String displayName) {
        return applyCourseState(eventId, courseId, organizationId, status, occurredAt, displayName, null, null);
    }

    /**
     * Applies a course state event and, when present, the visible name, parent course ID and cohort name.
     *
     * @param eventId identifier of the consumed event, for idempotency.
     * @param courseId affected course (cohort).
     * @param organizationId organization the event belongs to.
     * @param status normalized state the event reports.
     * @param occurredAt event timestamp, the ordering token.
     * @param displayName visible name; null when the event did not carry one.
     * @param parentCourseId parent course/subject identifier; null if none.
     * @param cohortName visible cohort or commission name; null if none.
     * @return the stored projection, or empty when the event was a duplicate, stale, or foreign.
     */
    @Transactional
    @SuppressWarnings("checkstyle:ParameterNumber")
    public Optional<CourseProjection> applyCourseState(final UUID eventId, final UUID courseId,
                                                       final UUID organizationId, final CourseStatus status,
                                                       final Instant occurredAt, final String displayName,
                                                       final UUID parentCourseId, final String cohortName) {
        java.util.Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (processedEventRepository.existsByEventId(eventId)) {
            return Optional.empty();
        }
        final Optional<CourseProjection> existing = courseRepository.findById(courseId);
        final CourseProjection course;
        if (existing.isPresent()) {
            course = existing.get();
            if (!course.getOrganizationId().equals(organizationId)) {
                rejectForeignOrganization(eventId, courseId, organizationId);
                return Optional.empty();
            }
            if (occurredAt.isBefore(course.getUpdatedAt())) {
                markProcessed(eventId);
                return Optional.empty();
            }
            course.refresh(status, occurredAt);
        } else {
            course = new CourseProjection(courseId, organizationId, status, occurredAt);
        }
        course.rememberName(displayName, occurredAt);
        course.rememberParentCourse(parentCourseId);
        course.rememberCohortName(cohortName);
        courseRepository.save(course);
        markProcessed(eventId);
        publishChange(courseId, occurredAt);
        return Optional.of(course);
    }

    /**
     * Applies a membership event, activating or closing the link.
     *
     * @param eventId identifier of the consumed event, for idempotency.
     * @param courseId affected course (cohort).
     * @param organizationId organization the event belongs to; rejected when the course is projected
     *                       under another one.
     * @param userId person the event refers to.
     * @param role role in the course.
     * @param active true for an enrollment or assignment, false for a leave or unassignment.
     * @param occurredAt event timestamp, the ordering token.
     * @return the stored membership, or empty when the event was a duplicate or arrived stale.
     */
    @Transactional
    public Optional<CourseMembershipProjection> applyMembership(final UUID eventId, final UUID courseId,
                                                                final UUID organizationId, final UUID userId,
                                                                final ParticipantRole role,
                                                                final boolean active, final Instant occurredAt) {
        java.util.Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (processedEventRepository.existsByEventId(eventId)) {
            return Optional.empty();
        }
        final Optional<CourseProjection> existingCourse = courseRepository.findById(courseId);
        final CourseProjection owner;
        if (existingCourse.isEmpty()) {
            // Courses may publish the first teacher assignment before the cohort activation event.
            // The membership event still establishes the course identity and tenant; keep it in a
            // conservative DRAFT state until a lifecycle event supplies the actual state.
            owner = new CourseProjection(courseId, organizationId, CourseStatus.DRAFT, occurredAt);
            courseRepository.save(owner);
        } else {
            owner = existingCourse.get();
        }
        if (!owner.getOrganizationId().equals(organizationId)) {
            rejectForeignOrganization(eventId, courseId, organizationId);
            return Optional.empty();
        }
        final Optional<CourseMembershipProjection> existing =
                membershipRepository.findByCourseIdAndUserId(courseId, userId);
        if (existing.isPresent() && occurredAt.isBefore(existing.get().getUpdatedAt())) {
            markProcessed(eventId);
            return Optional.empty();
        }
        final CourseMembershipProjection membership = existing.orElseGet(
                () -> new CourseMembershipProjection(courseId, userId, role, occurredAt));
        if (active) {
            membership.activate(role, occurredAt);
        } else {
            membership.deactivate(occurredAt);
        }
        membershipRepository.save(membership);
        markProcessed(eventId);
        publishChange(courseId, occurredAt);
        return Optional.of(membership);
    }

    /**
     * Drops an event that names another organization than the one that owns the course, so a forged
     * or misrouted event can neither change the course state nor inject members into it.
     *
     * @param eventId event identifier.
     * @param courseId course the event refers to.
     * @param organizationId organization the event claims.
     */
    private void rejectForeignOrganization(final UUID eventId, final UUID courseId, final UUID organizationId) {
        LOGGER.warn("Rejecting event {} for course {}: organization {} does not own it", eventId, courseId,
                organizationId);
        markProcessed(eventId);
    }

    /**
     * Publishes the change hook unless the writer is in backfill mode.
     *
     * <p>During the initial backfill the projection must be filled without waking whoever reacts to
     * a change, or a startup would provision chats for courses that already ended.</p>
     *
     * @param courseId course whose projection changed.
     * @param occurredAt moment of the change.
     */
    private void publishChange(final UUID courseId, final Instant occurredAt) {
        if (silentBackfill) {
            LOGGER.debug("Backfill mode: skipping the change hook for course {}", courseId);
            return;
        }
        events.publishEvent(new CourseProjectionChangedEvent(courseId, occurredAt));
    }

    /**
     * Records the event as consumed.
     *
     * @param eventId identifier of the event.
     */
    private void markProcessed(final UUID eventId) {
        processedEventRepository.save(new CourseProcessedEvent(eventId, Instant.now()));
    }
}

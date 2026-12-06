package com.utn.socialnotifications.chat.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.event.CourseProjectionChangedEvent;
import com.utn.socialnotifications.chat.course.listener.CourseLifecycleEventListener;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProcessedEventRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/**
 * Behaviour of {@link CourseProjectionWriter} (HU3/12, T04): idempotency, ordering, membership
 * activation and the internal change hook.
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
@DisplayName("HU3/12 / T04 — Course projection writer")
class CourseProjectionWriterTest {

    @Autowired
    private CourseProjectionWriter writer;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private CourseProcessedEventRepository processedEventRepository;

    @Autowired
    private CourseLifecycleEventListener courseLifecycleEventListener;

    @Autowired
    private ApplicationEvents events;

    @Test
    @DisplayName("An unknown course is created, never discarded")
    void unknownCourseIsCreated() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        Instant at = now();

        writer.applyCourseState(eventId, courseId, Organizations.ORG_A, CourseStatus.ACTIVE, at);

        CourseProjection stored = courseRepository.findById(courseId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CourseStatus.ACTIVE);
        assertThat(processedEventRepository.existsByEventId(eventId)).isTrue();
        assertThat(events.stream(CourseProjectionChangedEvent.class)).hasSize(1);
    }

    @Test
    @DisplayName("The visible name is kept and an older event does not replace it")
    void remembersTheDisplayName() {
        UUID courseId = UUID.randomUUID();
        Instant at = now();
        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, at, "Algoritmos");

        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, at.minusSeconds(30), "Viejo");

        assertThat(courseRepository.findById(courseId).orElseThrow().getDisplayName()).isEqualTo("Algoritmos");
    }

    @Test
    @DisplayName("A duplicated event leaves the projection untouched")
    void aDuplicatedEventIsIgnored() {
        UUID courseId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        Instant at = now();
        writer.applyCourseState(eventId, courseId, Organizations.ORG_A, CourseStatus.ACTIVE, at);

        writer.applyCourseState(eventId, courseId, Organizations.ORG_A, CourseStatus.ARCHIVED, at);

        assertThat(courseRepository.findById(courseId).orElseThrow().getStatus())
                .isEqualTo(CourseStatus.ACTIVE);
    }

    @Test
    @DisplayName("An older event does not roll the projection backwards")
    void anOlderEventIsIgnored() {
        UUID courseId = UUID.randomUUID();
        Instant newer = now();
        Instant older = newer.minusSeconds(60);
        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, newer);

        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.DRAFT, older);

        assertThat(courseRepository.findById(courseId).orElseThrow().getStatus())
                .isEqualTo(CourseStatus.ACTIVE);
    }

    @Test
    @DisplayName("A membership is activated and then closed without losing the row")
    void membershipActivatesAndCloses() {
        UUID courseId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, now());

        writer.applyMembership(UUID.randomUUID(), courseId, Organizations.ORG_A, userId, ParticipantRole.STUDENT, true, now());
        assertThat(membershipRepository.findByCourseIdAndActiveTrue(courseId)).hasSize(1);

        writer.applyMembership(UUID.randomUUID(), courseId, Organizations.ORG_A, userId, ParticipantRole.STUDENT, false,
                now().plusSeconds(1));

        CourseMembershipProjection stored =
                membershipRepository.findByCourseIdAndUserId(courseId, userId).orElseThrow();
        assertThat(stored.isActive()).isFalse();
        assertThat(membershipRepository.findByCourseIdAndActiveTrue(courseId)).isEmpty();
    }

    @Test
    @DisplayName("A professor assignment before activation is retained by the lifecycle consumer")
    void professorAssignmentBeforeActivationIsRetainedByLifecycleConsumer() {
        UUID courseId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        UUID assignmentEventId = UUID.randomUUID();
        UUID activationEventId = UUID.randomUUID();
        Instant assignmentAt = now();
        Instant activationAt = assignmentAt.plusSeconds(6);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        String assignmentPayload = "{\"course_cohort_id\":\"" + courseId
                + "\",\"professor_id\":\"" + professorId + "\",\"role\":\"PROFESSOR\"}";
        String activationPayload = "{\"course_cohort_id\":\"" + courseId + "\"}";
        courseLifecycleEventListener.onCourseEvent(courseEvent(assignmentEventId, "PROFESSOR_ASSIGNED",
                assignmentAt, assignmentPayload), acknowledgment);
        courseLifecycleEventListener.onCourseEvent(courseEvent(activationEventId, "COURSE_COHORT_ACTIVATED",
                activationAt, activationPayload), acknowledgment);

        CourseProjection storedCourse = courseRepository.findById(courseId).orElseThrow();
        CourseMembershipProjection storedMembership = membershipRepository
                .findByCourseIdAndUserId(courseId, professorId).orElseThrow();
        assertThat(storedCourse.getStatus()).isEqualTo(CourseStatus.ACTIVE);
        assertThat(storedCourse.getOrganizationId()).isEqualTo(Organizations.ORG_A);
        assertThat(storedMembership.getRole()).isEqualTo(ParticipantRole.PROFESSOR);
        assertThat(storedMembership.isActive()).isTrue();
        verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    }

    @Test
    @DisplayName("An event of another organization cannot change the state of a course it does not own")
    void aForeignOrganizationCannotChangeTheCourse() {
        UUID courseId = UUID.randomUUID();
        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, now());

        UUID forged = UUID.randomUUID();
        writer.applyCourseState(forged, courseId, Organizations.ORG_B, CourseStatus.ARCHIVED, now().plusSeconds(5));

        CourseProjection stored = courseRepository.findById(courseId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CourseStatus.ACTIVE);
        assertThat(stored.getOrganizationId()).isEqualTo(Organizations.ORG_A);
        assertThat(processedEventRepository.existsByEventId(forged)).isTrue();
    }

    @Test
    @DisplayName("An event of another organization cannot inject members into a course it does not own")
    void aForeignOrganizationCannotInjectMembers() {
        UUID courseId = UUID.randomUUID();
        UUID intruder = UUID.randomUUID();
        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, now());

        writer.applyMembership(UUID.randomUUID(), courseId, Organizations.ORG_B, intruder, ParticipantRole.STUDENT,
                true, now().plusSeconds(5));

        assertThat(membershipRepository.findByCourseIdAndUserId(courseId, intruder)).isEmpty();
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private static String courseEvent(final UUID eventId, final String eventType, final Instant occurredAt,
                                      final String payload) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"" + occurredAt
                + "\",\"organization_id\":\"" + Organizations.ORG_A + "\",\"payload\":" + payload + "}";
    }

    @Test
    @DisplayName("Backfill mode fills the projection without firing the change hook")
    void backfillModeStaysSilent() {
        final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        final CourseProjectionWriter silentWriter = new CourseProjectionWriter(courseRepository,
                membershipRepository, processedEventRepository, publisher, true);
        final UUID courseId = UUID.randomUUID();

        silentWriter.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, now());

        assertThat(courseRepository.findById(courseId)).isPresent();
        verifyNoInteractions(publisher);
    }

    @Test
    @DisplayName("Parent course ID and cohort name are stored in the projection")
    void remembersParentCourseAndCohortName() {
        final UUID courseId = UUID.randomUUID();
        final UUID parentId = UUID.randomUUID();
        final Instant at = now();
        writer.applyCourseState(UUID.randomUUID(), courseId, Organizations.ORG_A, CourseStatus.ACTIVE, at, "Programacion", parentId, "Grupo 1");

        final CourseProjection stored = courseRepository.findById(courseId).orElseThrow();
        assertThat(stored.getDisplayName()).isEqualTo("Programacion");
        assertThat(stored.getParentCourseId()).isEqualTo(parentId);
        assertThat(stored.getCohortName()).isEqualTo("Grupo 1");
    }
}
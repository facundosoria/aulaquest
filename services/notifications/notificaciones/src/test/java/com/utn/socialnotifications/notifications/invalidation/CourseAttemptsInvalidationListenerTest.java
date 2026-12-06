package com.utn.socialnotifications.notifications.invalidation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.notifications.stream.NotificationStreamDispatcher;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEvent;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.support.Acknowledgment;

class CourseAttemptsInvalidationListenerTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final Instant EVENT_TIME = Instant.parse("2026-11-22T10:00:00Z");
    private static final Instant CLOCK_TIME = Instant.parse("2026-11-22T10:00:05Z");

    private CourseProjectionRepository courseRepository;
    private CourseMembershipProjectionRepository membershipRepository;
    private NotificationStreamDispatcher dispatcher;
    private Acknowledgment acknowledgment;
    private CourseAttemptsInvalidationListener listener;

    @BeforeEach
    void setUp() {
        courseRepository = mock(CourseProjectionRepository.class);
        membershipRepository = mock(CourseMembershipProjectionRepository.class);
        dispatcher = mock(NotificationStreamDispatcher.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new CourseAttemptsInvalidationListener(
                courseRepository,
                membershipRepository,
                dispatcher,
                OBJECT_MAPPER,
                Clock.fixed(CLOCK_TIME, ZoneOffset.UTC));
    }

    @Test
    void dispatchesOnlyToActiveNonStudentMembers() {
        when(courseRepository.findById(COURSE_ID)).thenReturn(Optional.of(
                new CourseProjection(COURSE_ID, Organizations.ORG_A, CourseStatus.ACTIVE, EVENT_TIME)));
        when(membershipRepository.findByCourseIdAndActiveTrue(COURSE_ID)).thenReturn(List.of(
                new CourseMembershipProjection(COURSE_ID, PROFESSOR_ID, ParticipantRole.PROFESSOR, EVENT_TIME),
                new CourseMembershipProjection(COURSE_ID, STUDENT_ID, ParticipantRole.STUDENT, EVENT_TIME)));

        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        ArgumentCaptor<NotificationStreamEvent> eventCaptor = ArgumentCaptor.forClass(NotificationStreamEvent.class);
        verify(dispatcher).dispatch(eq(Organizations.ORG_A), eq(PROFESSOR_ID), eventCaptor.capture());
        verify(dispatcher, never()).dispatch(any(), eq(STUDENT_ID), any());
        verifyNoMoreInteractions(dispatcher);

        NotificationStreamEvent event = eventCaptor.getValue();
        assertEquals(NotificationStreamEventType.RESOURCE_CHANGED, event.type());
        assertEquals(CLOCK_TIME, event.occurredAt());
        assertEquals(0L, event.unreadCount());
        assertNull(event.notification());
        assertEquals(
                Map.of("resource", "course-attempts",
                        "scope", Map.of(
                                "course_id", COURSE_ID.toString(),
                                "challenge_id", CHALLENGE_ID.toString())),
                event.data());
        verify(acknowledgment).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ATTEMPT_STATUS_CHANGED",
            "CHALLENGE_COMPLETED",
            "CHALLENGE_ABORTED",
            "ATTEMPT_EXPIRED",
            "CHALLENGE_REVERSED",
            "CHALLENGE_RESULT_RECTIFIED"
    })
    void handlesEveryAttemptEventType(final String eventType) {
        when(courseRepository.findById(COURSE_ID)).thenReturn(Optional.of(
                new CourseProjection(COURSE_ID, Organizations.ORG_A, CourseStatus.ACTIVE, EVENT_TIME)));
        when(membershipRepository.findByCourseIdAndActiveTrue(COURSE_ID)).thenReturn(List.of(
                new CourseMembershipProjection(COURSE_ID, PROFESSOR_ID, ParticipantRole.PROFESSOR, EVENT_TIME)));

        listener.onChallengeEvent(
                envelope(eventType, Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verify(dispatcher).dispatch(eq(Organizations.ORG_A), eq(PROFESSOR_ID), any(NotificationStreamEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresUnrelatedEventTypes() {
        listener.onChallengeEvent(
                envelope("CHALLENGE_PUBLISHED", Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verifyNoInteractions(courseRepository, membershipRepository, dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsEventWhenCourseBelongsToAnotherOrganization() {
        when(courseRepository.findById(COURSE_ID)).thenReturn(Optional.of(
                new CourseProjection(COURSE_ID, Organizations.ORG_B, CourseStatus.ACTIVE, EVENT_TIME)));

        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verifyNoInteractions(membershipRepository, dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsEventWhenCourseIsUnknown() {
        when(courseRepository.findById(COURSE_ID)).thenReturn(Optional.empty());

        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verifyNoInteractions(membershipRepository, dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void omitsChallengeIdFromScopeWhenAbsent() {
        when(courseRepository.findById(COURSE_ID)).thenReturn(Optional.of(
                new CourseProjection(COURSE_ID, Organizations.ORG_A, CourseStatus.ACTIVE, EVENT_TIME)));
        when(membershipRepository.findByCourseIdAndActiveTrue(COURSE_ID)).thenReturn(List.of(
                new CourseMembershipProjection(COURSE_ID, PROFESSOR_ID, ParticipantRole.PROFESSOR, EVENT_TIME)));

        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, COURSE_ID, null),
                acknowledgment);

        ArgumentCaptor<NotificationStreamEvent> eventCaptor = ArgumentCaptor.forClass(NotificationStreamEvent.class);
        verify(dispatcher).dispatch(eq(Organizations.ORG_A), eq(PROFESSOR_ID), eventCaptor.capture());
        assertEquals(
                Map.of("resource", "course-attempts",
                        "scope", Map.of("course_id", COURSE_ID.toString())),
                eventCaptor.getValue().data());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acksMalformedPayloadWithoutDispatch() {
        listener.onChallengeEvent("{not json", acknowledgment);

        verifyNoInteractions(courseRepository, membershipRepository, dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acksWhenOrganizationMissing() {
        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", null, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verifyNoInteractions(courseRepository, membershipRepository, dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acksWhenCourseIdMissing() {
        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, null, CHALLENGE_ID),
                acknowledgment);

        verifyNoInteractions(courseRepository, membershipRepository, dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acksAndDoesNotThrowWhenRepositoryFails() {
        when(courseRepository.findById(COURSE_ID))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verifyNoInteractions(dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void keepsDispatchingToOtherMembersWhenOneDispatchFails() {
        UUID firstProfessor = UUID.randomUUID();
        UUID secondProfessor = UUID.randomUUID();
        when(courseRepository.findById(COURSE_ID)).thenReturn(Optional.of(
                new CourseProjection(COURSE_ID, Organizations.ORG_A, CourseStatus.ACTIVE, EVENT_TIME)));
        when(membershipRepository.findByCourseIdAndActiveTrue(COURSE_ID)).thenReturn(List.of(
                new CourseMembershipProjection(COURSE_ID, firstProfessor, ParticipantRole.PROFESSOR, EVENT_TIME),
                new CourseMembershipProjection(COURSE_ID, secondProfessor, ParticipantRole.PROFESSOR, EVENT_TIME)));
        doThrow(new IllegalStateException("ws down"))
                .when(dispatcher).dispatch(eq(Organizations.ORG_A), eq(firstProfessor), any());

        listener.onChallengeEvent(
                envelope("ATTEMPT_STATUS_CHANGED", Organizations.ORG_A, COURSE_ID, CHALLENGE_ID),
                acknowledgment);

        verify(dispatcher).dispatch(eq(Organizations.ORG_A), eq(secondProfessor), any());
        verify(acknowledgment).acknowledge();
    }

    private static String envelope(final String eventType, final UUID organizationId,
                                   final UUID courseId, final UUID challengeId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (courseId != null) {
            payload.put("id_course", courseId.toString());
        }
        if (challengeId != null) {
            payload.put("challenge_id", challengeId.toString());
        }
        payload.put("id_user", STUDENT_ID.toString());
        payload.put("id_attempt", ATTEMPT_ID.toString());

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("event_id", EVENT_ID.toString());
        root.put("event_type", eventType);
        root.put("event_version", 1);
        root.put("timestamp", EVENT_TIME.toString());
        root.put("producer", "tema-03-challenges-service");
        if (organizationId != null) {
            root.put("organization_id", organizationId.toString());
        }
        root.put("payload", payload);
        try {
            return OBJECT_MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

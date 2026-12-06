package com.utn.socialnotifications.notifications.evaluationreview.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.evaluationreview.model.EvaluationReviewPending;
import com.utn.socialnotifications.notifications.evaluationreview.repository.EvaluationReviewPendingRepository;
import com.utn.socialnotifications.notifications.evaluationreview.repository.EvaluationReviewProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class EvaluationReviewNotificationServiceTest {

    private static final String PRODUCER = "tema-07-llm-service";
    private static final String TYPE = "EVALUATION_REVIEW_PENDING";

    private final UUID courseId = UUID.randomUUID();
    private final UUID teacherId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID organizationId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();

    private CourseIaCalibrationRepository courses;
    private EvaluationReviewPendingRepository pending;
    private UserNotificationRepository notifications;
    private UserNotificationService notificationService;
    private EvaluationReviewProcessedEventRepository processed;
    private EvaluationReviewNotificationService service;

    @BeforeEach
    void setUp() {
        courses = mock(CourseIaCalibrationRepository.class);
        pending = mock(EvaluationReviewPendingRepository.class);
        notifications = mock(UserNotificationRepository.class);
        notificationService = mock(UserNotificationService.class);
        processed = mock(EvaluationReviewProcessedEventRepository.class);
        service = new EvaluationReviewNotificationService(courses, pending, notifications, notificationService,
                processed);
        CourseIaCalibration course = mock(CourseIaCalibration.class);
        when(course.getTitularDocenteId()).thenReturn(teacherId);
        when(courses.findById(courseId)).thenReturn(Optional.of(course));
        when(processed.existsById(any())).thenReturn(false);
        when(pending.existsById(any())).thenReturn(false);
        when(notifications.findUnreadByReference(any(), any(), anyString(), anyString()))
                .thenReturn(Optional.empty());
    }

    @Test
    void firstUnderReviewAttemptCreatesTheGroupedNoticeWithLinkAndPublishesIt() {
        when(pending.countByTeacherIdAndReferenceKey(teacherId, challengeId.toString())).thenReturn(1L);

        service.handle(underReview(attemptId, challengeId.toString()));

        ArgumentCaptor<UserNotification> saved = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications).save(saved.capture());
        UserNotification notice = saved.getValue();
        assertEquals(TYPE, notice.getNotificationType());
        assertEquals(teacherId, notice.getUserId());
        assertEquals(organizationId, notice.getOrganizationId());
        assertEquals(challengeId.toString(), notice.getReferenceKey());
        assertEquals("Tenés 1 nota de la IA para revisar en un desafío del curso.", notice.getBody());
        assertEquals("/courses/" + courseId + "/review-queue?challengeId=" + challengeId, notice.getTargetUrl());
        assertFalse(notice.isRead());
        verify(notificationService).publishReceived(notice);
        verify(pending).lockGroup(teacherId + "|" + challengeId);
        verify(pending).save(any(EvaluationReviewPending.class));
        verify(processed).save(any());
    }

    @Test
    void secondAttemptUpdatesTheUnreadNoticeAndPublishesUpdateWithoutANewOne() {
        UserNotification existing = unreadNotice();
        when(notifications.findUnreadByReference(teacherId, organizationId, TYPE, challengeId.toString()))
                .thenReturn(Optional.of(existing));
        when(pending.countByTeacherIdAndReferenceKey(teacherId, challengeId.toString())).thenReturn(3L);

        service.handle(underReview(attemptId, challengeId.toString()));

        assertEquals("Tenés 3 notas de la IA para revisar en un desafío del curso.", existing.getBody());
        verify(notifications).save(existing);
        verify(notificationService).publishUpdated(existing);
        verify(notificationService, never()).publishReceived(any());
    }

    @Test
    void attemptWithoutChallengeGroupsByCourseAndLinksToTheQueue() {
        when(pending.countByTeacherIdAndReferenceKey(teacherId, "course-" + courseId)).thenReturn(1L);

        service.handle(underReview(attemptId, null));

        ArgumentCaptor<UserNotification> saved = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications).save(saved.capture());
        assertEquals("course-" + courseId, saved.getValue().getReferenceKey());
        assertEquals("/courses/" + courseId + "/review-queue", saved.getValue().getTargetUrl());
    }

    @Test
    void invalidChallengeIdIsTreatedAsMissing() {
        service.handle(underReview(attemptId, "no-es-uuid"));

        ArgumentCaptor<UserNotification> saved = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications).save(saved.capture());
        assertEquals("course-" + courseId, saved.getValue().getReferenceKey());
    }

    @Test
    void repeatedUnderReviewOfTheSameAttemptIsNotCountedTwice() {
        when(pending.existsById(attemptId)).thenReturn(true);

        service.handle(underReview(attemptId, challengeId.toString()));

        verify(pending, never()).save(any());
        verify(notifications, never()).save(any());
        verify(processed).save(any());
    }

    @Test
    void redeliveredEventIsIgnored() {
        when(processed.existsById(eventId)).thenReturn(true);

        service.handle(underReview(attemptId, challengeId.toString()));

        verifyNoInteractions(notifications, notificationService);
        verify(pending, never()).save(any());
    }

    @Test
    void courseWithoutTitularOrNotProjectedIsNotNoticedNorMarked() {
        UUID other = UUID.randomUUID();
        service.handle(event("SCORE_UNDER_REVIEW", 1, payload(attemptId, other, challengeId.toString())));
        CourseIaCalibration noTitular = mock(CourseIaCalibration.class);
        when(courses.findById(courseId)).thenReturn(Optional.of(noTitular));
        service.handle(underReview(attemptId, challengeId.toString()));

        verifyNoInteractions(notifications);
        verify(processed, never()).save(any());
    }

    @Test
    void invalidEnvelopesAreDiscarded() {
        service.handle(new EventEnvelope<>(null, "SCORE_UNDER_REVIEW", 1, Instant.now(), PRODUCER, organizationId,
                payload(attemptId, courseId, null)));
        service.handle(event("SCORE_UNDER_REVIEW", 2, payload(attemptId, courseId, null)));
        service.handle(event("SCORE_UNDER_REVIEW", null, payload(attemptId, courseId, null)));
        service.handle(event("SCORE_UNDER_REVIEW", 1, "texto"));
        service.handle(event("SCORE_UNDER_REVIEW", 1, Map.of("course_cohort_id", courseId.toString())));
        service.handle(event("SCORE_UNDER_REVIEW", 1, Map.of("attempt_id", "xx")));
        service.handle(event("SCORE_UNDER_REVIEW", 1, Map.of("attempt_id", attemptId.toString())));
        service.handle(event("SCORE_UNDER_REVIEW", 1, Map.of("attempt_id", attemptId.toString(),
                "course_cohort_id", "xx")));
        service.handle(event("OTRO_EVENTO", 1, payload(attemptId, courseId, null)));

        verifyNoInteractions(notifications, notificationService);
        verify(pending, never()).save(any());
    }

    @Test
    void missingOrganizationFailsSoTheEventGoesToTheErrorHandler() {
        EventEnvelope<?> envelope = new EventEnvelope<>(eventId, "SCORE_UNDER_REVIEW", 1, Instant.now(), PRODUCER,
                null, payload(attemptId, courseId, null));

        assertThrows(MissingEventOrganizationException.class, () -> service.handle(envelope));
        verify(pending, never()).save(any());
    }

    @Test
    void scoreCalculatedOfARegisteredAttemptDecrementsTheNotice() {
        EvaluationReviewPending registered = pendingAttempt();
        when(pending.findById(attemptId)).thenReturn(Optional.of(registered));
        when(pending.countByTeacherIdAndReferenceKey(teacherId, challengeId.toString())).thenReturn(2L);
        UserNotification existing = unreadNotice();
        when(notifications.findUnreadByReference(teacherId, organizationId, TYPE, challengeId.toString()))
                .thenReturn(Optional.of(existing));

        service.handle(event("SCORE_CALCULATED", 1, payload(attemptId, courseId, challengeId.toString())));

        verify(pending).delete(registered);
        assertEquals("Tenés 2 notas de la IA para revisar en un desafío del curso.", existing.getBody());
        verify(notificationService).publishUpdated(existing);
        verify(notificationService, never()).markAsRead(any(), any(), any());
        verify(processed).save(any());
    }

    @Test
    void lastScoreCalculatedMarksTheNoticeAsReadThroughTheService() {
        EvaluationReviewPending registered = pendingAttempt();
        when(pending.findById(attemptId)).thenReturn(Optional.of(registered));
        when(pending.countByTeacherIdAndReferenceKey(teacherId, challengeId.toString())).thenReturn(0L);
        UserNotification existing = unreadNotice();
        when(notifications.findUnreadByReference(teacherId, organizationId, TYPE, challengeId.toString()))
                .thenReturn(Optional.of(existing));

        service.handle(event("SCORE_CALCULATED", 1, payload(attemptId, courseId, challengeId.toString())));

        assertEquals("Ya no quedan notas de la IA para revisar en un desafío del curso.", existing.getBody());
        verify(notificationService).markAsRead(eq(teacherId), eq(organizationId), eq(existing.getId()));
        verify(notificationService, never()).publishUpdated(any());
    }

    @Test
    void scoreCalculatedWithoutAnUnreadNoticeOnlyRemovesThePendingAttempt() {
        EvaluationReviewPending registered = pendingAttempt();
        when(pending.findById(attemptId)).thenReturn(Optional.of(registered));

        service.handle(event("SCORE_CALCULATED", 1, payload(attemptId, courseId, challengeId.toString())));

        verify(pending).delete(registered);
        verify(notifications, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    void scoreCalculatedOfAnUnregisteredAttemptDoesNothing() {
        when(pending.findById(attemptId)).thenReturn(Optional.empty());

        service.handle(event("SCORE_CALCULATED", 1, payload(attemptId, courseId, challengeId.toString())));

        verify(pending, never()).delete(any());
        verifyNoInteractions(notifications, notificationService);
        assertTrue(true);
    }

    private EventEnvelope<?> underReview(final UUID attempt, final String challenge) {
        return event("SCORE_UNDER_REVIEW", 1, payload(attempt, courseId, challenge));
    }

    private EventEnvelope<?> event(final String type, final Integer version, final Object payload) {
        return new EventEnvelope<>(eventId, type, version, Instant.now(), PRODUCER, organizationId, payload);
    }

    private Map<String, Object> payload(final UUID attempt, final UUID course, final String challenge) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("attempt_id", attempt.toString());
        payload.put("course_cohort_id", course.toString());
        payload.put("learner_id", UUID.randomUUID().toString());
        if (challenge != null) {
            payload.put("challenge_id", challenge);
        }
        return payload;
    }

    private EvaluationReviewPending pendingAttempt() {
        return new EvaluationReviewPending(attemptId, organizationId, courseId, challengeId, teacherId,
                challengeId.toString(), Instant.now());
    }

    private UserNotification unreadNotice() {
        return UserNotification.forReference(UUID.randomUUID(), new NotificationOwner(teacherId, organizationId),
                new UserNotification.ReferencedContent("Notas de la IA para revisar", "x", null), Instant.now(),
                new UserNotification.ReferenceSource(TYPE, challengeId.toString(), UUID.randomUUID()));
    }
}

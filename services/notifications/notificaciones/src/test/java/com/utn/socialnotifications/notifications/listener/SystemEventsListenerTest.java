package com.utn.socialnotifications.notifications.listener;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.socialnotifications.notifications.service.ChallengePublishNotificationService;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class SystemEventsListenerTest {

    private static final Set<String> SYSTEM_NOTIFICATIONS_ALLOWED = Set.of(
            "ACADEMIC_DATA_EXPIRING", "STUDENT_AT_HIGH_RISK", "EXPORT_READY", "DATA_RETENTION_EXPIRING",
            "PREAVISO_90D_CONSERVACION", "VENCIMIENTO_5A_CONSERVACION",
            "DRAFT_COURSE_CALIBRATION_MISSING", "MANUAL_STUDENT_NOTICE_REQUESTED",
            "MANUAL_CORRECTION_DUE_SOON", "MANUAL_CORRECTION_HANDED_TO_AI",
            "MANUAL_CORRECTION_WITHOUT_SUGGESTION", "STUDENT_ABSENCE_ALERT", "INTEGRITY_REVIEW_REQUESTED",
            "AI_TEACHER_KEY_SUSPENDED", "AI_TEACHER_KEY_NO_BALANCE", "AI_TEACHER_KEY_REPLACED",
            "AI_TEACHER_KEY_AUTO_DEACTIVATED", "AI_FALLBACK_USED", "AI_FALLBACK_CAP_REACHED",
            "AI_FUNCTION_MODE_CHANGE_SCHEDULED", "AI_FUNCTION_MODE_CHANGED",
            "AI_FUNCTION_RETURNED_TO_ORGANIZATION", "AI_GRADING_MOVED_TO_MANUAL");
    private static final List<String> AI_MODE_NOTICES = List.of(
            "AI_TEACHER_KEY_SUSPENDED", "AI_TEACHER_KEY_NO_BALANCE", "AI_TEACHER_KEY_REPLACED",
            "AI_TEACHER_KEY_AUTO_DEACTIVATED", "AI_FALLBACK_USED", "AI_FALLBACK_CAP_REACHED",
            "AI_FUNCTION_MODE_CHANGE_SCHEDULED", "AI_FUNCTION_MODE_CHANGED",
            "AI_FUNCTION_RETURNED_TO_ORGANIZATION", "AI_GRADING_MOVED_TO_MANUAL");
    private static final Set<String> CHALLENGES_ALLOWED = Set.of("CHALLENGE_COMPLETED", "RANKING_PERCENTILE_REACHED",
            "PRACTICAL_RETEST_FINISHED");
    private static final Set<String> MODERATION_ALLOWED = Set.of("AI_GOVERNANCE_ALERT");
    private static final Set<String> COURSES_ALLOWED = Set.of("COURSE_COHORT_ACTIVATED");

    private final NotificationService notificationService = mock(NotificationService.class);
    private final ChallengePublishNotificationService challengePublish = mock(ChallengePublishNotificationService.class);
    private final SystemEventsListener listener =
            new SystemEventsListener(notificationService, challengePublish, new ObjectMapper());

    @Test
    void challengeResultsRouteToNotificationService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onChallengeResults("json-one", ack);
        verify(notificationService).processEvent("json-one", ack, CHALLENGES_ALLOWED);
        verify(challengePublish, never()).process(any(), any());
    }

    @Test
    void publishedChallengeRoutesToPublishService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onChallengeResults("{\"event_type\":\"CHALLENGE_PUBLISHED\"}", ack);
        verify(challengePublish).process(any(), eq(ack));
        verify(notificationService, never()).processEvent(any(String.class), any(), any());
    }

    @Test
    void malformed_published_challenge_throws_clear_error() throws Exception {
        Acknowledgment ack = mock(Acknowledgment.class);
        ObjectMapper mockedMapper = mock(ObjectMapper.class);
        ObjectNode root = new ObjectMapper().createObjectNode();
        root.put("event_type", "CHALLENGE_PUBLISHED");
        when(mockedMapper.readTree(anyString())).thenReturn(root);
        when(mockedMapper.readValue(anyString(), any(TypeReference.class)))
                .thenThrow(new JsonParseException(null, "bad"));
        SystemEventsListener failingListener = new SystemEventsListener(
                notificationService, challengePublish, mockedMapper);

        assertThrows(IllegalArgumentException.class,
                () -> failingListener.onChallengeResults("{}", ack));
    }

    @Test
    void challengeResultsEnvelopeRoutesToNotificationService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<?> envelope = EventEnvelope.create("CHALLENGE_COMPLETED", "challenges-service", Organizations.ORG_A, Map.of());
        listener.onChallengeResults(envelope, ack);
        verify(notificationService).processEvent(envelope, ack, CHALLENGES_ALLOWED);
    }

    @Test
    void published_challenge_envelope_routes_to_publish_service() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<?> envelope = new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_PUBLISHED", 1,
                Instant.parse("2026-10-01T10:00:00Z"), "challenges-service", Organizations.ORG_A, Map.of(
                "docente_id", UUID.randomUUID().toString(),
                "comision_id", UUID.randomUUID().toString(),
                "title", "TP1",
                "due_date", "2026-10-10T10:00:00Z",
                "student_user_ids", List.of(UUID.randomUUID().toString())));

        listener.onChallengeResults(envelope, ack);

        verify(challengePublish).process(any(), eq(ack));
        verify(notificationService, never()).processEvent(any(EventEnvelope.class), any(), any());
    }

    @Test
    void emailRequestOnNotificationsTopicIsLeftToTheMailConsumer() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onSystemNotifications("{\"event_type\":\"EMAIL_2FA\"}", ack);
        verify(notificationService, never()).processEvent(any(String.class), any(), any());
        verify(ack).acknowledge();
    }

    @Test
    void emailEnvelopeIsLeftToTheMailConsumer() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<?> envelope = EventEnvelope.create("EMAIL_2FA", "identity-service", Organizations.ORG_A, Map.of());
        listener.onSystemNotifications(envelope, ack);
        verify(notificationService, never()).processEvent(any(EventEnvelope.class), any(), any());
        verify(ack).acknowledge();
    }

    @Test
    void systemNotificationsRouteToNotificationService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onSystemNotifications("json-two", ack);
        verify(notificationService).processEvent("json-two", ack, SYSTEM_NOTIFICATIONS_ALLOWED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aiModeNoticesAreAcceptedAndUnlistedTypesStayIgnored() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onSystemNotifications("json-ai", ack);
        ArgumentCaptor<Set<String>> allowed = ArgumentCaptor.forClass(Set.class);
        verify(notificationService).processEvent(eq("json-ai"), eq(ack), allowed.capture());

        for (String type : AI_MODE_NOTICES) {
            org.junit.jupiter.api.Assertions.assertTrue(allowed.getValue().contains(type), type);
        }
        org.junit.jupiter.api.Assertions.assertFalse(allowed.getValue().contains("AI_NOT_A_LISTED_NOTICE"));
    }

    @Test
    void systemNotificationsEnvelopeRoutesToNotificationService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<?> envelope = EventEnvelope.create("EXPORT_READY", "system-service", Organizations.ORG_A, Map.of());
        listener.onSystemNotifications(envelope, ack);
        verify(notificationService).processEvent(envelope, ack, SYSTEM_NOTIFICATIONS_ALLOWED);
    }

    @Test
    void systemModerationRoutesToNotificationService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onSystemModeration("json-moderation", ack);
        verify(notificationService).processEvent("json-moderation", ack, MODERATION_ALLOWED);
    }

    @Test
    void system_moderation_envelope_routes_to_notification_service() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<?> envelope = EventEnvelope.create("AI_GOVERNANCE_ALERT", "llm-service", Organizations.ORG_A, Map.of());

        listener.onSystemModeration(envelope, ack);

        verify(notificationService).processEvent(envelope, ack, MODERATION_ALLOWED);
    }

    @Test
    void coursesLifecycleRoutesToNotificationService() {
        Acknowledgment ack = mock(Acknowledgment.class);
        listener.onCoursesLifecycle("json-courses", ack);
        verify(notificationService).processEvent("json-courses", ack, COURSES_ALLOWED);
    }

    @Test
    void envelopeOverloadUsesTheSameCourseAllowlist() {
        Acknowledgment ack = mock(Acknowledgment.class);
        EventEnvelope<String> event = new EventEnvelope<>(
                UUID.randomUUID(), "COURSE_ARCHIVED", 1, Instant.now(), "courses", Organizations.ORG_A, "payload");
        listener.onCoursesLifecycle(event, ack);
        verify(notificationService).processEvent(event, ack, COURSES_ALLOWED);
    }
}

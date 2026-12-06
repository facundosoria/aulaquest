package com.utn.socialnotifications.notifications.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ModerationIncidentAlertListenerTest {

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private NotificationRepository notificationRepository;
    private InAppChannel inAppChannel;
    private CourseProjectionService courseProjection;
        private ModerationIncidentAlertListener listener;

    private final UUID teacherId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID senderId = UUID.randomUUID();
    private final UUID incidentId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        processedEventRepository = mock(ProcessedEventRepository.class);
        notificationRepository = mock(NotificationRepository.class);
        inAppChannel = mock(InAppChannel.class);
        courseProjection = mock(CourseProjectionService.class);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));

        listener = new ModerationIncidentAlertListener(
                objectMapper,
                processedEventRepository,
                notificationRepository,
                inAppChannel,
                courseProjection
        );
    }

    @Test
    @DisplayName("Con HIGH se notifica a los docentes del curso, excluyendo al emisor")
    void shouldNotifyTeachersOnHighSeverity() {
        CourseMembershipProjection teacherMembership = new CourseMembershipProjection(
                courseId, teacherId, ParticipantRole.PROFESSOR, Instant.now());
        CourseMembershipProjection senderMembership = new CourseMembershipProjection(
                courseId, senderId, ParticipantRole.PROFESSOR, Instant.now());
        when(courseProjection.activeMembers(courseId))
                .thenReturn(List.of(teacherMembership, senderMembership));
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onChatEvent(highIncident(Organizations.ORG_A));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(1)).save(captor.capture());
        verify(inAppChannel, times(1)).send(any());
        verify(processedEventRepository).save(any());
        assertEquals(teacherId, captor.getValue().getRecipientId());
        assertEquals(Organizations.ORG_A, captor.getValue().getOrganizationId());
    }

    @Test
    @DisplayName("Un incidente sin organization_id se rechaza para reintento y DLT")
    void shouldRejectAnEventWithoutOrganization() {
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        assertThrows(MissingEventOrganizationException.class, () -> listener.onChatEvent(highIncident(null)));

        verify(notificationRepository, never()).save(any());
        verify(inAppChannel, never()).send(any());
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("Un incidente de otra organizacion notifica a sus docentes dentro de esa organizacion")
    void shouldNotifyTeachersInTheEventOrganization() {
        CourseMembershipProjection teacherMembership = new CourseMembershipProjection(
                courseId, teacherId, ParticipantRole.PROFESSOR, Instant.now());
        when(courseProjection.activeMembers(courseId))
                .thenReturn(List.of(teacherMembership));
        when(courseProjection.ownerOf(courseId)).thenReturn(java.util.Optional.of(Organizations.ORG_B));
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onChatEvent(highIncident(Organizations.ORG_B));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(1)).save(captor.capture());
        assertEquals(teacherId, captor.getValue().getRecipientId());
        assertEquals(Organizations.ORG_B, captor.getValue().getOrganizationId());
    }

    @Test
    @DisplayName("Un evento que declara una organizacion que no es duena del curso se descarta")
    void shouldDropAnEventThatClaimsAnotherOrganizationsCourse() {
        when(courseProjection.ownerOf(courseId)).thenReturn(java.util.Optional.of(Organizations.ORG_A));
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onChatEvent(highIncident(Organizations.ORG_B));

        verify(notificationRepository, never()).save(any());
        verify(inAppChannel, never()).send(any());
    }

    private String highIncident(final UUID organizationId) {
        String organization = organizationId == null ? "" : "\"organization_id\": \"" + organizationId + "\",";
        return """
                {
                  "event_id": "%s",
                  "event_type": "MODERATION_INCIDENT_CREATED",
                  %s
                  "payload": {
                    "incident_id": "%s",
                    "message_id": "%s",
                    "course_id": "%s",
                    "sender_id": "%s",
                    "severity": "HIGH",
                    "category": "THREAT"
                  }
                }
                """.formatted(eventId, organization, incidentId, UUID.randomUUID(), courseId, senderId);
    }

    @Test
    @DisplayName("Con MEDIUM no se notifica a nadie")
    void shouldNotNotifyOnMediumSeverity() {
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        String json = """
                {
                  "event_id": "%s",
                  "event_type": "MODERATION_INCIDENT_CREATED",
                  "payload": {
                    "incident_id": "%s",
                    "message_id": "%s",
                    "course_id": "%s",
                    "sender_id": "%s",
                    "severity": "MEDIUM",
                    "category": "OFFENSIVE"
                  }
                }
                """.formatted(eventId, incidentId, UUID.randomUUID(), courseId, senderId);

        listener.onChatEvent(json);

        verify(notificationRepository, never()).save(any());
        verify(inAppChannel, never()).send(any());
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("Un evento duplicado no notifica dos veces")
    void shouldIgnoreDuplicateEvent() {
        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        String json = """
                {
                  "event_id": "%s",
                  "event_type": "MODERATION_INCIDENT_CREATED",
                  "payload": {
                    "incident_id": "%s",
                    "severity": "HIGH"
                  }
                }
                """.formatted(eventId, incidentId);

        listener.onChatEvent(json);

        verify(notificationRepository, never()).save(any());
        verify(inAppChannel, never()).send(any());
    }

    @Test
    @DisplayName("Con course_id null (1:1 de staff), no hay docentes a quienes notificar")
    void shouldNotifyNobodyWhenCourseIdIsNull() {
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        String json = """
                {
                  "event_id": "%s",
                  "event_type": "MODERATION_INCIDENT_CREATED",
                  "organization_id": "%s",
                  "payload": {
                    "incident_id": "%s",
                    "message_id": "%s",
                    "sender_id": "%s",
                    "severity": "HIGH",
                    "category": "HARASSMENT"
                  }
                }
                """.formatted(eventId, Organizations.ORG_A, incidentId, UUID.randomUUID(), senderId);

        listener.onChatEvent(json);

        verify(notificationRepository, never()).save(any());
        verify(inAppChannel, never()).send(any());
        verify(courseProjection, never()).activeMembers(any());
    }
}

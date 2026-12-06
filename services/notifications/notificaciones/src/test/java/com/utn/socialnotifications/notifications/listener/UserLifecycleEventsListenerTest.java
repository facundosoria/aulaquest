package com.utn.socialnotifications.notifications.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonSync;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.PasswordChangedEventHandler;
import com.utn.socialnotifications.notifications.service.StudentProfileProjectionService;
import com.utn.socialnotifications.notifications.stream.NotificationStreamRegistry;
import com.utn.socialnotifications.notifications.terms.TermsNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class UserLifecycleEventsListenerTest {

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private PasswordChangedEventHandler passwordChangedEventHandler;
    private StudentProfileProjectionService studentProfileProjectionService;
    private NotificationStreamRegistry notificationStreamRegistry;
    private TermsNotificationService termsNotificationService;
    private DirectoryPersonSync directorySync;
    private Acknowledgment acknowledgment;
    private UserLifecycleEventsListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = org.springframework.http.converter.json.Jackson2ObjectMapperBuilder.json()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        processedEventRepository = mock(ProcessedEventRepository.class);
        passwordChangedEventHandler = mock(PasswordChangedEventHandler.class);
        studentProfileProjectionService = mock(StudentProfileProjectionService.class);
        notificationStreamRegistry = mock(NotificationStreamRegistry.class);
        termsNotificationService = mock(TermsNotificationService.class);
        directorySync = mock(DirectoryPersonSync.class);
        acknowledgment = mock(Acknowledgment.class);

        listener = new UserLifecycleEventsListener(
                objectMapper,
                processedEventRepository,
                passwordChangedEventHandler,
                studentProfileProjectionService,
                notificationStreamRegistry,
                termsNotificationService,
                directorySync
        );
    }

    @Test
    void consumesValidPasswordChangedEventAndDelegatesToHandler() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T14:05:10.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "changed_at": "2026-09-27T14:05:10.101Z",
                    "trigger": "USER_CHANGE"
                  }
                }
                """.formatted(eventId, studentId);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        ArgumentCaptor<PasswordChangedEvent> eventCaptor =
                ArgumentCaptor.forClass(PasswordChangedEvent.class);
        verify(passwordChangedEventHandler).handle(eventCaptor.capture());

        PasswordChangedEvent domainEvent = eventCaptor.getValue();
        assertEquals(studentId, domainEvent.studentId());
        assertEquals(Instant.parse("2026-09-27T14:05:10.101Z"), domainEvent.changedAt());

        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesStudentRegisteredEventAndUpdatesProjection() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant timestamp = Instant.parse("2026-09-27T10:00:00Z");
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "STUDENT-REGISTERED",
                  "event_version": 1,
                  "timestamp": "%s",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s"
                  }
                }
                """.formatted(eventId, timestamp, studentId);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(studentProfileProjectionService).onStudentRegistered(studentId, Organizations.ORG_A, timestamp);
        verify(directorySync).refresh(studentId, Organizations.ORG_A);
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void refreshesTheDirectoryInTheOrganizationTheEventNames() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "STUDENT_REGISTERED",
                  "event_version": 1,
                  "timestamp": "2026-10-24T10:00:00Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "%s",
                  "payload": { "user_id": "%s" }
                }
                """.formatted(eventId, organizationId, studentId);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(directorySync).refresh(studentId, organizationId);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesProfileCompletedEventAndUpdatesProjection() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant completedAt = Instant.parse("2026-09-27T11:00:00Z");
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROFILE-COMPLETED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T11:00:00.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "completed_at": "%s"
                  }
                }
                """.formatted(eventId, studentId, completedAt);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(studentProfileProjectionService).onProfileCompleted(studentId, Organizations.ORG_A, completedAt);
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesTourCompletedEventAndUpdatesProjection() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant completedAt = Instant.parse("2026-09-27T12:00:00Z");
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "TOUR-COMPLETED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T12:00:00.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "completed_at": "%s"
                  }
                }
                """.formatted(eventId, studentId, completedAt);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(studentProfileProjectionService).onTourCompleted(studentId, Organizations.ORG_A, completedAt);
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void suspensionEventClosesStreamsForItsOrganization() {
        UUID eventId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION_SUSPENDED", organizationId);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry).suspendOrganization(organizationId, eventId);
        verify(notificationStreamRegistry, never()).reactivateOrganization(any());
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void reactivationEventAllowsStreamsForItsOrganizationAgain() {
        UUID eventId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION-REACTIVATED", organizationId);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry).reactivateOrganization(organizationId);
        verify(notificationStreamRegistry, never()).suspendOrganization(any(), any());
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anOrganizationEventFromAnotherProducerIsIgnored() {
        UUID eventId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION_SUSPENDED", organizationId)
                .replace("tema-01-users-service", "tema-99-intruder");
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry, never()).suspendOrganization(any(), any());
        verify(notificationStreamRegistry, never()).reactivateOrganization(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anOrganizationEventWithoutOrganizationIsRejectedForRetry() {
        UUID eventId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION_SUSPENDED", UUID.randomUUID())
                .replaceFirst("\"organization_id\": \"[^\"]+\",", "");
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        assertThrows(MissingEventOrganizationException.class, () -> listener.onUserEvent(json, acknowledgment));

        verify(notificationStreamRegistry, never()).suspendOrganization(any(), any());
        verify(notificationStreamRegistry, never()).suspendOrganization(any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void aUserEventWithoutOrganizationIsRejectedForRetryAndNothingIsProjected() {
        UUID eventId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "STUDENT-REGISTERED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T10:00:00Z",
                  "producer": "tema-01-users-service",
                  "payload": {"user_id": "%s"}
                }
                """.formatted(eventId, UUID.randomUUID());
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        assertThrows(MissingEventOrganizationException.class, () -> listener.onUserEvent(json, acknowledgment));

        verify(studentProfileProjectionService, never()).onStudentRegistered(any(), any(), any());
        verify(directorySync, never()).refresh(any(), any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void anOrganizationGivenInThePayloadIsUsedWhenTheEnvelopeHasNone() {
        UUID eventId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION-REACTIVATED", organizationId)
                .replaceFirst("\"organization_id\": \"[^\"]+\",", "")
                .replace("\"payload\": {}", "\"payload\": {\"organization_id\": \"" + organizationId + "\"}");
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry).reactivateOrganization(organizationId);
    }

    @Test
    void anUnreadableOrganizationInThePayloadIsRejectedForRetry() {
        UUID eventId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION-REACTIVATED", UUID.randomUUID())
                .replaceFirst("\"organization_id\": \"[^\"]+\",", "")
                .replace("\"payload\": {}", "\"payload\": {\"organization_id\": \"nope\"}");
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        assertThrows(MissingEventOrganizationException.class, () -> listener.onUserEvent(json, acknowledgment));
        verify(notificationStreamRegistry, never()).reactivateOrganization(any());
    }

    @Test
    void aReactivationFromAnotherProducerIsIgnored() {
        UUID eventId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION-REACTIVATED", UUID.randomUUID())
                .replace("tema-01-users-service", "tema-99-intruder");
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry, never()).reactivateOrganization(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anUnknownEventTypeIsAcknowledgedAndRemembered() {
        UUID eventId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "SOMETHING_ELSE", UUID.randomUUID());
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    private static String organizationLifecycleEvent(final UUID eventId, final String eventType,
                                                     final UUID organizationId) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "event_version": 1,
                  "timestamp": "2026-10-18T10:00:00Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "%s",
                  "payload": {}
                }
                """.formatted(eventId, eventType, organizationId);
    }

    @Test
    void defaultUsersProducerIsCanonicalUsersService() {
        assertEquals("tema-01-users-service", listener.getUsersProducer());
    }

    @Test
    void customConfiguredUsersProducerIsHonored() {
        String customProducer = "custom-users-service";
        UserLifecycleEventsListener customListener = new UserLifecycleEventsListener(
                objectMapper,
                processedEventRepository,
                passwordChangedEventHandler,
                studentProfileProjectionService,
                notificationStreamRegistry,
                termsNotificationService,
                directorySync
        );
        customListener.setUsersProducer(customProducer);

        assertEquals(customProducer, customListener.getUsersProducer());

        UUID eventId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION_SUSPENDED", organizationId)
                .replace("tema-01-users-service", customProducer);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        customListener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry).suspendOrganization(organizationId, eventId);
    }

    @Test
    void customProducerListenerIgnoresDefaultProducerEvent() {
        UserLifecycleEventsListener customListener = new UserLifecycleEventsListener(
                objectMapper,
                processedEventRepository,
                passwordChangedEventHandler,
                studentProfileProjectionService,
                notificationStreamRegistry,
                termsNotificationService,
                directorySync
        );
        customListener.setUsersProducer("custom-users-service");

        UUID eventId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION_SUSPENDED", organizationId);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        customListener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry, never()).suspendOrganization(any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anOrganizationEventFromTheLegacyProducerNameIsIgnored() {
        UUID eventId = UUID.randomUUID();
        String json = organizationLifecycleEvent(eventId, "ORGANIZATION_SUSPENDED", UUID.randomUUID())
                .replace("tema-01-users-service", "tema-01-users");
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(notificationStreamRegistry, never()).suspendOrganization(any(), any());
        verify(notificationStreamRegistry, never()).reactivateOrganization(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesAccountDeactivatedEventAndUpdatesProjection() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant timestamp = Instant.parse("2026-09-27T14:00:00Z");
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "ACCOUNT-DEACTIVATED",
                  "event_version": 1,
                  "timestamp": "%s",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s"
                  }
                }
                """.formatted(eventId, timestamp, studentId);

        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onUserEvent(json, acknowledgment);

        verify(studentProfileProjectionService).onAccountDeactivated(studentId, Organizations.ORG_A, timestamp);
        verify(directorySync).deactivate(studentId);
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsAlreadyProcessedEventIdWithoutDelegating() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T14:05:10.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "changed_at": "2026-09-27T14:05:10.101Z",
                    "trigger": "USER_CHANGE"
                  }
                }
                """.formatted(eventId, studentId);

        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        listener.onUserEvent(json, acknowledgment);

        verify(passwordChangedEventHandler, never()).handle(any());
        verify(studentProfileProjectionService, never()).onStudentRegistered(any(), any(), any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresUnsupportedEventVersionWithoutCrashing() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 2,
                  "timestamp": "2026-09-27T14:05:10.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "changed_at": "2026-09-27T14:05:10.101Z",
                    "trigger": "USER_CHANGE"
                  }
                }
                """.formatted(eventId, studentId);

        listener.onUserEvent(json, acknowledgment);

        verify(passwordChangedEventHandler, never()).handle(any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void handlesMalformedJsonGracefully() {
        listener.onUserEvent("{ bad-json", acknowledgment);

        verify(passwordChangedEventHandler, never()).handle(any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void blank_payload_is_acknowledged_without_work() {
        listener.onUserEvent(" ", acknowledgment);

        verify(passwordChangedEventHandler, never()).handle(any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void missing_event_type_is_acknowledged_without_work() {
        String json = """
                {
                  "event_id": "%s",
                  "event_version": 1,
                  "timestamp": "2026-09-27T14:05:10.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {}
                }
                """.formatted(UUID.randomUUID());

        listener.onUserEvent(json, acknowledgment);

        verify(passwordChangedEventHandler, never()).handle(any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void password_changed_with_missing_or_invalid_payload_is_marked_processed() {
        UUID missingEventId = UUID.randomUUID();
        UUID invalidEventId = UUID.randomUUID();
        String missingJson = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T14:05:10.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {"user_id": "%s"}
                }
                """.formatted(missingEventId, UUID.randomUUID());
        String invalidJson = """
                {
                  "event_id": "%s",
                  "event_type": "PASSWORD-CHANGED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T14:05:10.123Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {"user_id": "not-a-uuid", "changed_at": "not-an-instant"}
                }
                """.formatted(invalidEventId);

        listener.onUserEvent(missingJson, acknowledgment);
        listener.onUserEvent(invalidJson, acknowledgment);

        verify(passwordChangedEventHandler, never()).handle(any());
        verify(processedEventRepository, org.mockito.Mockito.times(2)).save(any(ProcessedEvent.class));
        verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    }

    @Test
    void profile_events_fall_back_to_envelope_timestamp_when_payload_timestamp_is_invalid() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant timestamp = Instant.parse("2026-09-27T11:00:00Z");
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROFILE-COMPLETED",
                  "event_version": 1,
                  "timestamp": "%s",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {
                    "user_id": "%s",
                    "completed_at": "not-an-instant"
                  }
                }
                """.formatted(eventId, timestamp, studentId);

        listener.onUserEvent(json, acknowledgment);

        verify(studentProfileProjectionService).onProfileCompleted(studentId, Organizations.ORG_A, timestamp);
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void missing_or_invalid_user_id_skips_projection_but_marks_processed() {
        UUID missingEventId = UUID.randomUUID();
        UUID invalidEventId = UUID.randomUUID();
        String missingJson = """
                {
                  "event_id": "%s",
                  "event_type": "STUDENT-REGISTERED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T10:00:00Z",
                  "producer": "tema-01-users-service"
                }
                """.formatted(missingEventId);
        String invalidJson = """
                {
                  "event_id": "%s",
                  "event_type": "ACCOUNT-DEACTIVATED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T10:00:00Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": {"user_id": "not-a-uuid"}
                }
                """.formatted(invalidEventId);

        listener.onUserEvent(missingJson, acknowledgment);
        listener.onUserEvent(invalidJson, acknowledgment);

        verify(studentProfileProjectionService, never()).onStudentRegistered(any(), any(), any());
        verify(studentProfileProjectionService, never()).onAccountDeactivated(any(), any(), any());
        verify(processedEventRepository, org.mockito.Mockito.times(2)).save(any(ProcessedEvent.class));
        verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    }

    @Test
    void aDirectoryFailureStillAcknowledgesTheEvent() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "STUDENT_REGISTERED",
                  "event_version": 1,
                  "timestamp": "2026-10-22T10:00:00Z",
                  "producer": "tema-01-users-service",
                  "organization_id": "0a000000-0000-4000-8000-00000000000a",
                  "payload": { "user_id": "%s" }
                }
                """.formatted(eventId, studentId);
        when(processedEventRepository.existsById(eventId)).thenReturn(false);
        doThrow(new IllegalStateException("tpi-users down")).when(directorySync).refresh(studentId, Organizations.ORG_A);

        listener.onUserEvent(json, acknowledgment);

        verify(studentProfileProjectionService).onStudentRegistered(eq(studentId), any(), any());
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }
}

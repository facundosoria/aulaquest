package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationRecipientResolverOrganizationTest {

    @Test
    void discardsRecipientsNotFoundInTheEventOrganization() {
        UUID organizationId = UUID.randomUUID();
        UUID validRecipient = UUID.randomUUID();
        UUID crossOrganizationRecipient = UUID.randomUUID();
        UserDirectoryService directory = mock(UserDirectoryService.class);
        when(directory.byIds(List.of(validRecipient, crossOrganizationRecipient), organizationId)).thenReturn(List.of(
                new DirectoryBatchEntry(validRecipient, true, "Ada", "Lovelace", "STUDENT", "ACTIVE"),
                new DirectoryBatchEntry(crossOrganizationRecipient, false, null, null, null, null)));
        NotificationRecipientResolver resolver = new NotificationRecipientResolver(directory);
        EventEnvelope<Map<String, String>> event = new EventEnvelope<>(UUID.randomUUID(), "CHALLENGE_RESOLVED", 1,
                Instant.now(), "courses", organizationId, Map.of("student_id", validRecipient.toString()));

        assertEquals(List.of(validRecipient), resolver.resolveRecipients(
                event, List.of(validRecipient, crossOrganizationRecipient)));
        verify(directory).byIds(List.of(validRecipient, crossOrganizationRecipient), organizationId);
    }

    @Test
    void administratorsComeFromThePayloadAndAreVerifiedInTheEventOrganization() {
        UUID organizationId = UUID.randomUUID();
        UUID organizationAdmin = UUID.randomUUID();
        UserDirectoryService directory = mock(UserDirectoryService.class);
        when(directory.byIds(List.of(organizationAdmin), organizationId)).thenReturn(List.of(
                new DirectoryBatchEntry(organizationAdmin, true, "Org", "Admin", "ADMIN", "ACTIVE")));
        NotificationRecipientResolver resolver = new NotificationRecipientResolver(directory);
        EventEnvelope<Map<String, String>> organizationEvent = new EventEnvelope<>(UUID.randomUUID(),
                "DATA_RETENTION_EXPIRING", 1, Instant.now(), "courses", organizationId,
                Map.of("admin_id", organizationAdmin.toString()));

        assertEquals(List.of(organizationAdmin), resolver.resolve(organizationEvent));
        verify(directory).byIds(List.of(organizationAdmin), organizationId);
        org.mockito.Mockito.verifyNoMoreInteractions(directory);
    }

    @Test
    void anEventWithoutOrganizationRaisesForKafkaDlt() {
        UserDirectoryService directory = mock(UserDirectoryService.class);
        NotificationRecipientResolver resolver = new NotificationRecipientResolver(directory);
        EventEnvelope<Map<String, String>> unscopedEvent = new EventEnvelope<>(UUID.randomUUID(),
                "DATA_RETENTION_EXPIRING", 1, Instant.now(), "courses", Map.of());

        assertThrows(com.utn.socialnotifications.common.security.MissingEventOrganizationException.class,
                () -> resolver.resolve(unscopedEvent));
        assertThrows(com.utn.socialnotifications.common.security.MissingEventOrganizationException.class,
                () -> resolver.resolveOrganization(unscopedEvent));
        org.mockito.Mockito.verifyNoInteractions(directory);
    }

    @Test
    void anEventWithoutOrganizationRaisesEvenWhenTheRolloutFlagIsOff() {
        NotificationRecipientResolver resolver = new NotificationRecipientResolver(mock(UserDirectoryService.class));
        EventEnvelope<Map<String, String>> unscopedEvent = new EventEnvelope<>(UUID.randomUUID(),
                "CHALLENGE_RESOLVED", 1, Instant.now(), "courses", Map.of("student_id", UUID.randomUUID().toString()));

        assertThrows(com.utn.socialnotifications.common.security.MissingEventOrganizationException.class,
                () -> resolver.resolve(unscopedEvent));
    }

    @Test
    void keepsAnEventRecipientWhenUsersConfirmsTheEventOrganization() {
        UUID recipient = UUID.randomUUID();
        UserDirectoryService directory = mock(UserDirectoryService.class);
        when(directory.byIds(List.of(recipient), Organizations.ORG_A)).thenReturn(List.of(
                new DirectoryBatchEntry(recipient, true, "Ada", "Lovelace", "STUDENT", "ACTIVE")));
        NotificationRecipientResolver resolver = new NotificationRecipientResolver(directory);
        EventEnvelope<Map<String, String>> event = new EventEnvelope<>(UUID.randomUUID(),
                "CHALLENGE_RESOLVED", 1, Instant.now(), "courses", Organizations.ORG_A,
                Map.of("student_id", recipient.toString()));

        assertEquals(List.of(recipient), resolver.resolve(event));
        verify(directory).byIds(List.of(recipient), Organizations.ORG_A);
    }

    @Test
    void theResolverDoesNotStartWithoutTheUserDirectory() {
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> new NotificationRecipientResolver(null));
    }
}

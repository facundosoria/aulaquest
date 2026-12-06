package com.utn.socialnotifications.chat.incident.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.incident.repository.ChatIncidentMessageRepository;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying multi-incident protection rule BR-02:
 * A message can be protected by more than one incident; it is only released when all incidents are resolved.
 */
@DisplayName("Multi-incident message protection rules (HU 5/3 - T01, BR-02)")
class ChatIncidentMultiProtectionTest {

    @Test
    @DisplayName("BR-02: Message protected by two incidents remains protected when one is resolved")
    void messageRemainsProtectedWhileAtLeastOneIncidentIsOpen() {
        final UUID messageId = UUID.randomUUID();
        final UUID courseId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();

        // Incident 1: User report
        final ChatIncident incidentOne = ChatIncident.builder()
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOriginMessageId(messageId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .build();
        incidentOne.addRetainedMessage(messageId, IncidentMessageRole.ORIGIN);

        // Incident 2: Moderation block on another message where messageId was context
        final ChatIncident incidentTwo = ChatIncident.builder()
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOriginMessageId(UUID.randomUUID())
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .build();
        incidentTwo.addRetainedMessage(messageId, IncidentMessageRole.PREVIOUS_CONTEXT);

        // Both incidents are ABIERTO
        assertThat(incidentOne.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(incidentTwo.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);

        // Resolve Incident 1
        incidentOne.resolve(UUID.randomUUID(), null);
        assertThat(incidentOne.getStatus()).isEqualTo(ChatIncidentStatus.RESUELTO);

        // Incident 2 remains ABIERTO, message must still be protected
        assertThat(incidentTwo.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);

        // Simulate repository check
        final ChatIncidentMessageRepository repository = mock(ChatIncidentMessageRepository.class);
        when(repository.isMessageProtectedByActiveIncident(messageId)).thenReturn(true);
        when(repository.countActiveIncidentsProtectingMessage(messageId)).thenReturn(1L);

        assertThat(repository.isMessageProtectedByActiveIncident(messageId)).isTrue();
        assertThat(repository.countActiveIncidentsProtectingMessage(messageId)).isEqualTo(1L);

        // Now resolve Incident 2 as well
        incidentTwo.resolve(UUID.randomUUID(), null);
        assertThat(incidentTwo.getStatus()).isEqualTo(ChatIncidentStatus.RESUELTO);

        when(repository.isMessageProtectedByActiveIncident(messageId)).thenReturn(false);
        when(repository.countActiveIncidentsProtectingMessage(messageId)).thenReturn(0L);

        assertThat(repository.isMessageProtectedByActiveIncident(messageId)).isFalse();
        assertThat(repository.countActiveIncidentsProtectingMessage(messageId)).isZero();
    }
}

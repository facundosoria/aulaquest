package com.utn.socialnotifications.chat.incident.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.IncidentMessageRole;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link IncidentRetentionServiceImpl} (HU 5/3 - T02).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("IncidentRetentionServiceImpl Unit Tests (HU 5/3 - T02)")
class IncidentRetentionServiceImplTest {

    @Mock
    private ChatIncidentRepository incidentRepository;

    @Mock
    private ChatMessageRepository messageRepository;

    private IncidentRetentionServiceImpl service;

    private UUID courseId;
    private UUID channelId;

    @BeforeEach
    void setUp() {
        service = new IncidentRetentionServiceImpl(incidentRepository, messageRepository);
        courseId = UUID.randomUUID();
        channelId = UUID.randomUUID();
    }

    @Test
    @DisplayName("Returns empty when origin is null")
    void returnsEmptyWhenOriginIsNull() {
        final Optional<ChatIncident> result = service.retainOnModerationBlock(
                null, courseId, ModerationSeverity.HIGH, ThreadContext.empty());

        assertThat(result).isEmpty();
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Returns empty when courseId is null")
    void returnsEmptyWhenCourseIdIsNull() {
        final ChatMessage origin = createMessage(RetentionClass.SOCIAL);
        final Optional<ChatIncident> result = service.retainOnModerationBlock(
                origin, null, ModerationSeverity.HIGH, ThreadContext.empty());

        assertThat(result).isEmpty();
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Returns empty when retention class is not SOCIAL (BR-04)")
    void returnsEmptyWhenRetentionClassNotSocial() {
        final ChatMessage origin = createMessage(RetentionClass.ACADEMIC);
        final Optional<ChatIncident> result = service.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.HIGH, ThreadContext.empty());

        assertThat(result).isEmpty();
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Returns empty when severity is LOW or null (BR-02)")
    void returnsEmptyWhenSeverityLowOrNull() {
        final ChatMessage origin = createMessage(RetentionClass.SOCIAL);

        assertThat(service.retainOnModerationBlock(origin, courseId, ModerationSeverity.LOW, ThreadContext.empty()))
                .isEmpty();
        assertThat(service.retainOnModerationBlock(origin, courseId, null, ThreadContext.empty()))
                .isEmpty();

        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Saves incident and updates messages when severity is HIGH with partial context (BR-03)")
    void savesIncidentAndUpdatesMessagesWithPartialContext() {
        final ChatMessage origin = createMessage(RetentionClass.SOCIAL);
        final UUID prevId = UUID.randomUUID();
        final ThreadContext context = new ThreadContext(
                Optional.empty(),
                Optional.of(new ContextMessage(prevId, UUID.randomUUID(), AuthorRole.STUDENT, "prev", Instant.now())),
                Optional.empty()
        );

        when(incidentRepository.save(any(ChatIncident.class))).thenAnswer(invocation -> invocation.getArgument(0));

        final Optional<ChatIncident> result = service.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.HIGH, context);

        assertThat(result).isPresent();
        final ChatIncident incident = result.get();
        assertThat(incident.getRetainedMessages()).hasSize(2);
        assertThat(incident.getRetainedMessages()).anyMatch(m -> m.getMessageId().equals(origin.getId()) && m.getRole() == IncidentMessageRole.ORIGIN);
        assertThat(incident.getRetainedMessages()).anyMatch(m -> m.getMessageId().equals(prevId) && m.getRole() == IncidentMessageRole.PREVIOUS_CONTEXT);

        verify(incidentRepository).save(any(ChatIncident.class));
        verify(messageRepository).updateRetainedByIncident(eq(Set.of(origin.getId(), prevId)), eq(true));
    }

    private ChatMessage createMessage(final RetentionClass retentionClass) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channelId)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content("Message content")
                .retentionClass(retentionClass)
                .createdAt(Instant.now())
                .build();
    }
}

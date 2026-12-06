package com.utn.socialnotifications.chat.message;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.service.ExternalGroupBroadcastPublisher;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExternalGroupFanoutTest {

    private ExternalGroupBroadcastPublisher publisher;
    private ChatChannelRepository channels;
    private ExternalGroupFanout fanout;

    @BeforeEach
    void setUp() {
        publisher = mock(ExternalGroupBroadcastPublisher.class);
        channels = mock(ChatChannelRepository.class);
        fanout = new ExternalGroupFanout(publisher, channels);
    }

    @Test
    void aProfessorMentionPublishesOnceForTheCourse() {
        UUID courseId = UUID.randomUUID();
        ChatMessage message = message(AuthorRole.PROFESSOR, "hola @telegram y @discord");
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getCourseId()).thenReturn(courseId);
        when(channel.getOrganizationId()).thenReturn(Organizations.ORG_B);
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(channel));

        fanout.delivered(message);

        verify(publisher).publish(Organizations.ORG_B, courseId, message.getChannelId(), message.getContent(),
                List.of("TELEGRAM", "DISCORD"));
    }

    @Test
    void aStudentMentionPublishesNothing() {
        ChatMessage message = message(AuthorRole.STUDENT, "hola @telegram");

        fanout.delivered(message);

        verify(publisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    void aBlockedMessageIsNotADelivery() {
        ChatMessage message = message(AuthorRole.PROFESSOR, "@telegram");

        fanout.blocked(message);

        verify(channels, never()).findById(message.getChannelId());
    }

    private static ChatMessage message(final AuthorRole role, final String body) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(UUID.randomUUID())
                .author(UUID.randomUUID(), role)
                .content(body)
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(Instant.parse("2026-10-02T12:00:00Z"))
                .build();
    }
}

package com.utn.socialnotifications.chat.message;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.live.AgentFeedback;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AgentMentionTimeoutJobTest {

    private static final UUID CHANNEL = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID MESSAGE = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID INVOCATION = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID AUTHOR = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");

    private ChatMessageRepository messages;
    private ChatDelivery delivery;
    private AgentMentionTimeoutJob job;

    @BeforeEach
    void setUp() {
        messages = mock(ChatMessageRepository.class);
        delivery = mock(ChatDelivery.class);
        job = new AgentMentionTimeoutJob(messages, delivery, 60);
        when(messages.findAwaitedAgentMentions(any(), any(), eq(100))).thenReturn(List.of(mention()));
    }

    @Test
    void warnsOnceWhenThisReplicaClaimsTheWait() {
        when(messages.endAgentWait(eq(INVOCATION), any())).thenReturn(1);

        job.reportExpired();

        ArgumentCaptor<AgentFeedback> feedback = ArgumentCaptor.forClass(AgentFeedback.class);
        verify(delivery).notifyAgentFeedback(eq(AUTHOR), feedback.capture());
        org.junit.jupiter.api.Assertions.assertEquals("TIMEOUT", feedback.getValue().reason());
        org.junit.jupiter.api.Assertions.assertEquals("AGENT_UNAVAILABLE", feedback.getValue().eventType());
    }

    @Test
    void staysSilentWhenAnotherReplicaOrTheReplyAlreadyEndedTheWait() {
        when(messages.endAgentWait(eq(INVOCATION), any())).thenReturn(0);

        job.reportExpired();

        verify(delivery, never()).notifyAgentFeedback(any(), any());
    }

    @Test
    void staysSilentWhenThereIsNothingWaiting() {
        when(messages.findAwaitedAgentMentions(any(), any(), eq(100))).thenReturn(List.of());

        job.reportExpired();

        verify(messages, never()).endAgentWait(any(), any());
        verifyNoInteractions(delivery);
    }

    private static ChatMessage mention() {
        return ChatMessage.builder()
                .id(MESSAGE)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.STUDENT)
                .content("@agente")
                .moderationStatus(ModerationStatus.ALLOWED)
                .invocationId(INVOCATION)
                .createdAt(Instant.parse("2026-10-23T11:58:00Z"))
                .build();
    }
}

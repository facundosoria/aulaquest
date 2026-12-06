package com.utn.socialnotifications.chat.message;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.live.AgentFeedback;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AgentMentionResolvedListenerTest {

    private static final UUID EVENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID REQUEST = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHANNEL = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID MESSAGE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID AUTHOR = UUID.fromString("55555555-5555-5555-5555-555555555555");

    private ChatMessageRepository messages;
    private SendMessageUseCase sendMessages;
    private ChatDelivery delivery;
    private AgentMentionResolvedListener listener;

    @BeforeEach
    void setUp() {
        messages = mock(ChatMessageRepository.class);
        sendMessages = mock(SendMessageUseCase.class);
        delivery = mock(ChatDelivery.class);
        listener = new AgentMentionResolvedListener(new ObjectMapper(), messages, sendMessages, delivery);
        when(messages.findFirstByInvocationIdAndAuthorType(REQUEST, AuthorType.USER))
                .thenReturn(Optional.of(mention()));
        when(messages.findFirstByInvocationIdAndAuthorType(REQUEST, AuthorType.AGENT)).thenReturn(Optional.empty());
        when(messages.endAgentWait(eq(REQUEST), any())).thenReturn(1);
    }

    @Test
    void publishesTheAnswerWhenLlmResolvesIt() {
        listener.onEvent(envelope("tema-07-llm-service", "ANSWERED", "acá va la lista"));

        verify(sendMessages).postAgentReply(eq(CHANNEL), eq(MESSAGE), eq(REQUEST), eq("acá va la lista"), any());
        verifyNoInteractions(delivery);
    }

    @Test
    void ignoresAnotherProducer() {
        listener.onEvent(envelope("otro-servicio", "ANSWERED", "no"));

        verifyNoInteractions(sendMessages, delivery);
        verify(messages, never()).endAgentWait(any(), any());
    }

    @Test
    void doesNotWarnAgainAfterTheTimeoutAlreadyClaimedTheWait() {
        when(messages.endAgentWait(eq(REQUEST), any())).thenReturn(0);

        listener.onEvent(envelope("tema-07-llm-service", "BLOCKED", null));

        verifyNoInteractions(sendMessages);
        verify(delivery, never()).notifyAgentFeedback(any(), any());
    }

    @Test
    void stillPublishesALateAnswerAfterTheTimeout() {
        when(messages.endAgentWait(eq(REQUEST), any())).thenReturn(0);

        listener.onEvent(envelope("tema-07-llm-service", "ANSWERED", "llegó tarde"));

        verify(sendMessages).postAgentReply(eq(CHANNEL), eq(MESSAGE), eq(REQUEST), eq("llegó tarde"), any());
    }

    @Test
    void neverPublishesTwoAgentReplies() {
        when(messages.findFirstByInvocationIdAndAuthorType(REQUEST, AuthorType.AGENT))
                .thenReturn(Optional.of(mention()));

        listener.onEvent(envelope("tema-07-llm-service", "ANSWERED", "segunda"));

        verify(sendMessages, never()).postAgentReply(any(), any(), any(), any(), any());
    }

    @Test
    void warnsTheAuthorWithTheReasonWhenItClaimsTheWait() {
        listener.onEvent(envelope("tema-07-llm-service", "QUOTA_EXCEEDED", null));

        ArgumentCaptor<AgentFeedback> feedback = ArgumentCaptor.forClass(AgentFeedback.class);
        verify(delivery).notifyAgentFeedback(eq(AUTHOR), feedback.capture());
        verify(sendMessages, never()).postAgentReply(any(), any(), any(), any(), any());
        org.junit.jupiter.api.Assertions.assertEquals("AGENT_UNAVAILABLE", feedback.getValue().eventType());
        org.junit.jupiter.api.Assertions.assertEquals("QUOTA_EXCEEDED", feedback.getValue().reason());
    }

    private static ChatMessage mention() {
        return ChatMessage.builder()
                .id(MESSAGE)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.STUDENT)
                .content("@agente")
                .moderationStatus(ModerationStatus.ALLOWED)
                .invocationId(REQUEST)
                .createdAt(Instant.parse("2026-10-23T12:00:00Z"))
                .build();
    }

    private static String envelope(final String producer, final String status, final String reply) {
        final String replyJson = reply == null ? "" : ",\"reply_text\":\"" + reply + "\"";
        return """
                {"event_id":"%s","event_type":"AGENT_MENTION_RESOLVED","producer":"%s",\
                "source":"CHAT","payload":{"request_id":"%s","source":"CHAT","status":"%s"%s}}
                """.formatted(EVENT, producer, REQUEST, status, replyJson);
    }
}

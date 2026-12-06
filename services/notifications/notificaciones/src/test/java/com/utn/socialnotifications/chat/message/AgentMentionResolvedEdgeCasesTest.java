package com.utn.socialnotifications.chat.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Odd agent answers: a broken id, citations that cannot be read, an unknown failure status. */
class AgentMentionResolvedEdgeCasesTest {

    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID CHANNEL = UUID.randomUUID();
    private static final UUID MESSAGE = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final String LLM = "tema-07-llm-service";

    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final SendMessageUseCase send = mock(SendMessageUseCase.class);
    private final ChatDelivery delivery = mock(ChatDelivery.class);
    private final AgentMentionResolvedListener listener = new AgentMentionResolvedListener(new ObjectMapper(),
            messages, send, delivery);

    @BeforeEach
    void setUp() {
        when(messages.findFirstByInvocationIdAndAuthorType(REQUEST, AuthorType.USER)).thenReturn(Optional.of(
                ChatMessage.builder().id(MESSAGE).channelId(CHANNEL).author(AUTHOR, AuthorRole.STUDENT)
                        .content("@agente").moderationStatus(ModerationStatus.ALLOWED).invocationId(REQUEST)
                        .createdAt(Instant.parse("2026-10-23T12:00:00Z")).build()));
        when(messages.findFirstByInvocationIdAndAuthorType(REQUEST, AuthorType.AGENT)).thenReturn(Optional.empty());
        when(messages.endAgentWait(eq(REQUEST), any())).thenReturn(1);
    }

    @Test
    void anEventWithoutAReadableRequestIdIsIgnored() {
        listener.onEvent(event("\"request_id\":\"not-a-uuid\",\"status\":\"ANSWERED\""));
        listener.onEvent(event("\"status\":\"ANSWERED\""));

        verifyNoInteractions(send, delivery);
    }

    @Test
    void citationsThatCannotBeReadAreDropped() {
        listener.onEvent(event("\"request_id\":\"" + REQUEST + "\",\"status\":\"ANSWERED\",\"reply_text\":\"ok\","
                + "\"citations\":\"not a list\""));

        verify(send).postAgentReply(eq(CHANNEL), eq(MESSAGE), eq(REQUEST), eq("ok"), eq(List.of()));
    }

    @Test
    void readableCitationsTravelWithTheAnswer() {
        listener.onEvent(event("\"request_id\":\"" + REQUEST + "\",\"status\":\"ANSWERED\",\"reply_text\":\"ok\","
                + "\"citations\":[{\"document_name\":\"Apunte\",\"excerpt\":\"x\"}]"));

        verify(send).postAgentReply(eq(CHANNEL), eq(MESSAGE), eq(REQUEST), eq("ok"), anyList());
    }

    @Test
    void anUnknownFailureIsToldAsFailedWithoutABrokenRetryHint() {
        listener.onEvent(event("\"request_id\":\"" + REQUEST + "\",\"status\":\"WEIRD\","
                + "\"retry_after_seconds\":\"soon\""));

        final ArgumentCaptor<AgentFeedback> feedback = ArgumentCaptor.forClass(AgentFeedback.class);
        verify(delivery).notifyAgentFeedback(eq(AUTHOR), feedback.capture());
        assertThat(feedback.getValue().toString()).contains("FAILED");
        verify(send, never()).postAgentReply(any(), any(), any(), any(), any());
    }

    @Test
    void anUnreadableEventFailsTheRecord() {
        assertThrows(IllegalStateException.class, () -> listener.onEvent("{"));
    }

    private static String event(final String payload) {
        return "{\"event_type\":\"AGENT_MENTION_RESOLVED\",\"producer\":\"" + LLM + "\",\"source\":\"CHAT\","
                + "\"payload\":{" + payload + "}}";
    }
}

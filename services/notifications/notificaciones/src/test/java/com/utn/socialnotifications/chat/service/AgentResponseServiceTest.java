package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.RetentionClass;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentResponseServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-19T10:00:00Z");
    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID AGENT_ID = UUID.randomUUID();
    private static final UUID INVOCATION_ID = UUID.randomUUID();
    private static final UUID PARENT_MESSAGE_ID = UUID.randomUUID();

    private SendMessageUseCase sendMessages;
    private AgentResponseService agentResponseService;

    @BeforeEach
    void setUp() {
        sendMessages = mock(SendMessageUseCase.class);
        agentResponseService = new AgentResponseServiceImpl(sendMessages);
    }

    @Test
    @DisplayName("Delegates the agent response to the send path with the shared invocation id")
    void persistAgentResponseSucceeds() {
        String content = "Para recorrer una lista podés usar un bucle for o un forEach.";
        ChatMessage expected = message(ReplyType.THREAD_REPLY, PARENT_MESSAGE_ID);
        when(sendMessages.postAgentReply(CHANNEL_ID, PARENT_MESSAGE_ID, INVOCATION_ID, content,
                List.of(), AGENT_ID)).thenReturn(expected);

        ChatMessage result = agentResponseService.persistResponse(
                CHANNEL_ID, AGENT_ID, content, INVOCATION_ID, PARENT_MESSAGE_ID);

        assertNotNull(result);
        assertEquals(CHANNEL_ID, result.getChannelId());
        assertEquals(AGENT_ID, result.getAuthorId());
        assertEquals(AuthorRole.AGENT, result.getAuthorRole());
        assertEquals(AuthorType.AGENT, result.getAuthorType());
        assertEquals(RetentionClass.AI, result.getRetentionClass());
        assertEquals(INVOCATION_ID, result.getInvocationId());
        assertEquals(PARENT_MESSAGE_ID, result.getParentMessageId());
        assertEquals(ReplyType.THREAD_REPLY, result.getReplyType());
        assertEquals(ModerationStatus.ALLOWED, result.getModerationStatus());
        assertEquals(NOW, result.getCreatedAt());

        verify(sendMessages).postAgentReply(
                eq(CHANNEL_ID), eq(PARENT_MESSAGE_ID), eq(INVOCATION_ID), eq(content), eq(List.of()), eq(AGENT_ID));
    }

    @Test
    @DisplayName("Delegates a standalone agent response as a direct message")
    void persistAgentResponseWithoutParentMessage() {
        String content = "Respuesta autónoma.";
        ChatMessage expected = message(ReplyType.DIRECT, null);
        when(sendMessages.postAgentReply(CHANNEL_ID, null, INVOCATION_ID, content, List.of(), AGENT_ID))
                .thenReturn(expected);

        ChatMessage result = agentResponseService.persistResponse(
                CHANNEL_ID, AGENT_ID, content, INVOCATION_ID, null);

        assertNotNull(result);
        assertEquals(ReplyType.DIRECT, result.getReplyType());
        assertEquals(INVOCATION_ID, result.getInvocationId());
        assertEquals(RetentionClass.AI, result.getRetentionClass());
        verify(sendMessages).postAgentReply(
                eq(CHANNEL_ID), isNull(), eq(INVOCATION_ID), eq(content), eq(List.of()), eq(AGENT_ID));
    }

    private static ChatMessage message(final ReplyType replyType, final UUID parentId) {
        ChatMessage.Builder builder = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(CHANNEL_ID)
                .agentAuthor(AGENT_ID)
                .content("contenido")
                .moderationStatus(ModerationStatus.ALLOWED)
                .retentionClass(RetentionClass.AI)
                .invocationId(INVOCATION_ID)
                .createdAt(NOW);
        if (parentId != null) {
            builder.replyTo(parentId, replyType);
        }
        return builder.build();
    }
}

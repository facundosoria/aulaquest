package com.utn.socialnotifications.chat.teacher.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.ModerationPort;
import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("L5 - BroadcastBatchService Unit Tests")
@SuppressWarnings("PMD.CommentSize")
class BroadcastBatchServiceTest {

    private ConversationService conversationService;
    private SendMessageUseCase sendMessageUseCase;
    private ModerationPort moderationPort;
    private BroadcastBatchService broadcastService;

    private static final UUID ORG = com.utn.socialnotifications.support.Organizations.ORG_A;
    private final UUID teacherId = UUID.randomUUID();
    private final UUID student1 = UUID.randomUUID();
    private final UUID student2 = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        conversationService = mock(ConversationService.class);
        sendMessageUseCase = mock(SendMessageUseCase.class);
        moderationPort = mock(ModerationPort.class);
        broadcastService = new BroadcastBatchService(conversationService, sendMessageUseCase, moderationPort);
    }

    @Test
    @DisplayName("Fails fast when request contains invalid or empty inputs")
    void rejectsInvalidRequests() {
        assertThatThrownBy(() -> broadcastService.broadcast(teacherId, null, ORG))
                .isInstanceOf(InvalidChatRequestException.class);

        assertThatThrownBy(() -> broadcastService.broadcast(teacherId, new BroadcastBatchRequest(List.of(), "Hola", null), ORG))
                .isInstanceOf(InvalidChatRequestException.class);

        assertThatThrownBy(() -> broadcastService.broadcast(teacherId, new BroadcastBatchRequest(List.of(student1), "   ", null), ORG))
                .isInstanceOf(InvalidChatRequestException.class);

        assertThatThrownBy(() -> broadcastService.broadcast(teacherId, new BroadcastBatchRequest(List.of(student1), "a".repeat(2001), null), ORG))
                .isInstanceOf(InvalidChatRequestException.class);

        assertThatThrownBy(() -> broadcastService.broadcast(teacherId,
                new BroadcastBatchRequest(List.of(student1), "Hola", "b".repeat(BroadcastBatchService.MAX_BATCH_ID_LENGTH + 1)), ORG))
                .isInstanceOf(InvalidChatRequestException.class);
    }

    @Test
    @DisplayName("Moderates content once upfront and aborts immediately if blocked")
    void moderatesOnceAndAbortsIfBlocked() {
        when(moderationPort.moderate(any(), any(), any())).thenReturn(ModerationVerdict.BLOCKED);

        final BroadcastBatchRequest request = new BroadcastBatchRequest(List.of(student1, student2), "Spam o insulto", null);

        assertThatThrownBy(() -> broadcastService.broadcast(teacherId, request, ORG))
                .isInstanceOf(BroadcastModerationRejectedException.class)
                .hasMessageContaining("bloqueado");

        verify(moderationPort, times(1)).moderate(any(), any(), any());
        verify(conversationService, never()).open(any(), any(), any(), any(UUID.class));
        verify(sendMessageUseCase, never()).send(any());
    }

    @Test
    @DisplayName("Sends messages to recipients, reports successes and handles partial failures")
    void sendsToAllRecipientsAndReportsPartialFailures() {
        when(moderationPort.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);

        final UUID channel1 = UUID.randomUUID();
        final ConversationResponse conversation1 = new ConversationResponse(
                channel1, RoomKind.STUDENT_TEACHER, UUID.randomUUID(), null, true, null, List.of(student1, teacherId));
        when(conversationService.open(any(), any(), any(), any(UUID.class)))
                .thenReturn(conversation1)
                .thenThrow(new ChannelAccessDeniedException());

        final ChatMessage sentMessage = mock(ChatMessage.class);
        final UUID messageId = UUID.randomUUID();
        when(sentMessage.getId()).thenReturn(messageId);
        when(sendMessageUseCase.send(any(SendMessageCommand.class))).thenReturn(sentMessage);

        final BroadcastBatchRequest request = new BroadcastBatchRequest(
                List.of(student1, student2), "Estimados alumnos, manana clase de consulta", "batch-123");

        final BroadcastBatchResponse response = broadcastService.broadcast(teacherId, request, ORG);

        assertThat(response.batchId()).isEqualTo("batch-123");
        assertThat(response.totalRecipients()).isEqualTo(2);
        assertThat(response.sentCount()).isEqualTo(1);
        assertThat(response.failedCount()).isEqualTo(1);

        assertThat(response.recipients()).hasSize(2);
        assertThat(response.recipients().get(0).status()).isEqualTo(BroadcastDeliveryStatus.SENT);
        assertThat(response.recipients().get(0).messageId()).isEqualTo(messageId);

        assertThat(response.recipients().get(1).status()).isEqualTo(BroadcastDeliveryStatus.FAILED);
        assertThat(response.recipients().get(1).error()).isEqualTo(BroadcastBatchService.FAILURE_NOT_ALLOWED);

        verify(moderationPort, times(1)).moderate(any(), any(), any());
        verify(sendMessageUseCase, times(1)).send(any());
    }

    @Test
    @DisplayName("A failure nobody expected reaches the caller as a fixed code, never as the exception text")
    void anUnexpectedFailureIsReportedWithoutItsInternalMessage() {
        when(moderationPort.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);
        when(conversationService.open(any(), any(), any(), any(UUID.class)))
                .thenThrow(new IllegalStateException("could not execute statement; SQL [insert into chat_channel]"));

        final BroadcastBatchResponse response = broadcastService.broadcast(teacherId,
                new BroadcastBatchRequest(List.of(student1), "Aviso", "batch-boom"), ORG);

        assertThat(response.recipients().get(0).status()).isEqualTo(BroadcastDeliveryStatus.FAILED);
        assertThat(response.recipients().get(0).error()).isEqualTo(BroadcastBatchService.FAILURE_SEND);
    }

    @Test
    @DisplayName("A recipient whose message moderation refuses is reported with the moderation code")
    void aBlockedRecipientIsReportedWithTheModerationCode() {
        when(moderationPort.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);
        final ConversationResponse conversation = new ConversationResponse(
                UUID.randomUUID(), RoomKind.STUDENT_TEACHER, UUID.randomUUID(), null, true, null,
                List.of(student1, teacherId));
        when(conversationService.open(any(), any(), any(), any(UUID.class))).thenReturn(conversation);
        when(sendMessageUseCase.send(any(SendMessageCommand.class)))
                .thenThrow(new MessageBlockedException(UUID.randomUUID()));

        final BroadcastBatchResponse response = broadcastService.broadcast(teacherId,
                new BroadcastBatchRequest(List.of(student1), "Aviso", "batch-blocked"), ORG);

        assertThat(response.recipients().get(0).error()).isEqualTo(BroadcastBatchService.FAILURE_MODERATION);
    }

    @Test
    @DisplayName("Returns cached batch result when batch_id is repeated (idempotency)")
    void returnsCachedResultOnRepeatedBatchId() {
        when(moderationPort.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);

        final UUID channel1 = UUID.randomUUID();
        final ConversationResponse conversation1 = new ConversationResponse(
                channel1, RoomKind.STUDENT_TEACHER, UUID.randomUUID(), null, true, null, List.of(student1, teacherId));
        when(conversationService.open(any(), any(), any(), any(UUID.class))).thenReturn(conversation1);

        final ChatMessage sentMessage = mock(ChatMessage.class);
        when(sentMessage.getId()).thenReturn(UUID.randomUUID());
        when(sendMessageUseCase.send(any(SendMessageCommand.class))).thenReturn(sentMessage);

        final BroadcastBatchRequest request = new BroadcastBatchRequest(
                List.of(student1), "Aviso importante", "idempotent-batch-1");

        final BroadcastBatchResponse first = broadcastService.broadcast(teacherId, request, ORG);
        final BroadcastBatchResponse second = broadcastService.broadcast(teacherId, request, ORG);

        assertThat(first).isSameAs(second);
        verify(moderationPort, times(1)).moderate(any(), any(), any());
        verify(sendMessageUseCase, times(1)).send(any());
    }
}

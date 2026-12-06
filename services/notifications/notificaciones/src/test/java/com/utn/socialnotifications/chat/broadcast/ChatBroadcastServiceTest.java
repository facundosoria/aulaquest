package com.utn.socialnotifications.chat.broadcast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.crypto.MessageCipher;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.teacher.broadcast.BroadcastBatchService;
import com.utn.socialnotifications.chat.teacher.broadcast.BroadcastModerationRejectedException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpStatus;

class ChatBroadcastServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");

    private final ChatBroadcastRepository campaigns = mock(ChatBroadcastRepository.class);
    private final ChatBroadcastMessageRepository messages = mock(ChatBroadcastMessageRepository.class);
    private final ChatBroadcastRecipientRepository recipients = mock(ChatBroadcastRecipientRepository.class);
    private final CourseProjectionRepository courses = mock(CourseProjectionRepository.class);
    private final CourseMembershipProjectionRepository memberships =
            mock(CourseMembershipProjectionRepository.class);
    private final RequestAudience audience = mock(RequestAudience.class);
    private final ConversationService conversations = mock(ConversationService.class);
    private final SendMessageUseCase sendMessages = mock(SendMessageUseCase.class);
    private final BroadcastBatchService moderationGate = mock(BroadcastBatchService.class);
    private final MessageCipher cipher = mock(MessageCipher.class);
    private final ChatBroadcastService service = new ChatBroadcastService(campaigns, messages, recipients,
            courses, memberships, audience, conversations, sendMessages, moderationGate, cipher,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void sendsOncePerDeduplicatedRecipientAndCountsTheResults() {
        final UUID sender = UUID.randomUUID();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID room = UUID.randomUUID();
        activeCourse(course);
        activeMembership(course, sender);
        activeMembership(course, first);
        activeMembership(course, second);
        when(audience.roleOf(any())).thenReturn(ParticipantRole.STUDENT);
        when(conversations.open(any(), any(), any(), eq(Organizations.ORG_A))).thenReturn(new ConversationResponse(room,
                RoomKind.STUDENT_TEACHER, course, RoomAccess.OPEN, true, null, List.of()));
        when(sendMessages.send(any())).thenAnswer(invocation -> message(room));
        when(cipher.encrypt(any(), any())).thenReturn("encrypted");
        when(campaigns.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(messages.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final BroadcastResponse response = service.broadcast(sender, ParticipantRole.PROFESSOR, Organizations.ORG_A,
                new CreateBroadcastRequest("Aviso", "Hola a todos",
                        List.of(new BroadcastRecipientRequest(first, course),
                                new BroadcastRecipientRequest(second, course),
                                new BroadcastRecipientRequest(first, course))));

        assertEquals(2, response.recipientCount());
        assertEquals(2, response.message().recipientCount());
        assertEquals(2, response.message().sentCount());
        assertEquals(0, response.message().failedCount());
        assertEquals("Hola a todos", response.message().body());
        verify(sendMessages, times(2)).send(any(SendMessageCommand.class));
        verify(moderationGate, times(1)).requireTextApproved(any(), any());
        verify(recipients, times(2)).save(any());
        verify(messages, times(2)).save(any());
    }

    @Test
    void replaysACreateWithTheSameIdempotencyKeyWithoutSendingAgain() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW, "create:key");
        final ChatBroadcastMessage message = new ChatBroadcastMessage(messageId, campaignId, "encrypted",
                NOW, 1, "create:key");
        final ChatBroadcastRecipient row = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                messageId, recipient, course);
        when(campaigns.findBySenderIdAndRequestId(sender, "create:key")).thenReturn(Optional.of(campaign));
        when(messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId)).thenReturn(Optional.of(message));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(messageId)).thenReturn(List.of(row));
        when(cipher.decrypt("encrypted", ChatBroadcast.contentContext(campaignId))).thenReturn("Hola");

        final BroadcastResponse response = service.broadcast(sender, ParticipantRole.PROFESSOR, Organizations.ORG_A,
                new CreateBroadcastRequest("Aviso", "Hola",
                        List.of(new BroadcastRecipientRequest(recipient, course))), "key");

        assertEquals("Hola", response.message().body());
        verify(sendMessages, never()).send(any());
        verify(campaigns, never()).save(any());
    }

    @Test
    void replaysAnAppendWithTheSameIdempotencyKeyWithoutSendingAgain() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage message = new ChatBroadcastMessage(messageId, campaignId, "encrypted",
                NOW, 1, "append:key");
        final ChatBroadcastRecipient row = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                messageId, recipient, course);
        when(campaigns.findById(campaignId)).thenReturn(Optional.of(campaign));
        when(messages.findByBroadcastIdAndRequestId(campaignId, "append:key"))
                .thenReturn(Optional.of(message));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(messageId)).thenReturn(List.of(row));
        when(cipher.decrypt("encrypted", ChatBroadcast.contentContext(campaignId))).thenReturn("Hola");

        final BroadcastMessageResponse response = service.appendMessage(sender, ParticipantRole.PROFESSOR, Organizations.ORG_A,
                campaignId, new AppendBroadcastMessageRequest("Hola"), "key");

        assertEquals("Hola", response.body());
        verify(sendMessages, never()).send(any());
        verify(messages, never()).save(any());
    }
    @Test
    void appendsAnotherMessageToTheSameCampaignAndAudience() {
        final UUID sender = UUID.randomUUID();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID room = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID firstMessageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage firstMessage = new ChatBroadcastMessage(firstMessageId, campaignId,
                "encrypted", NOW.minusSeconds(60), 2);
        final ChatBroadcastRecipient firstRow = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, first, course);
        final ChatBroadcastRecipient secondRow = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, second, course);
        activeCourse(course);
        activeMembership(course, sender);
        activeMembership(course, first);
        activeMembership(course, second);
        when(campaigns.findById(campaignId)).thenReturn(Optional.of(campaign));
        when(messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId))
                .thenReturn(Optional.of(firstMessage));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(firstMessageId))
                .thenReturn(List.of(firstRow, secondRow));
        when(audience.roleOf(any())).thenReturn(ParticipantRole.STUDENT);
        when(conversations.open(any(), any(), any(), eq(Organizations.ORG_A))).thenReturn(new ConversationResponse(room,
                RoomKind.STUDENT_TEACHER, course, RoomAccess.OPEN, true, null, List.of()));
        when(sendMessages.send(any())).thenAnswer(invocation -> message(room));
        when(cipher.encrypt(any(), any())).thenReturn("encrypted");
        when(messages.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final BroadcastMessageResponse response = service.appendMessage(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, campaignId,
                new AppendBroadcastMessageRequest("Segundo aviso"));

        assertEquals(campaignId, response.broadcastId());
        assertEquals(2, response.recipientCount());
        assertEquals(2, response.sentCount());
        assertEquals(0, response.failedCount());
        assertEquals("Segundo aviso", response.body());
        verify(recipients, times(2)).save(any());

        final ArgumentCaptor<SendMessageCommand> commands = ArgumentCaptor.forClass(SendMessageCommand.class);
        verify(sendMessages, times(2)).send(commands.capture());
        assertTrue(commands.getAllValues().stream()
                .allMatch(command -> command.clientMessageId().startsWith(response.messageId() + ":")));
        assertTrue(commands.getAllValues().stream()
                .allMatch(command -> campaignId.equals(command.broadcastId())));
    }

    @Test
    void returnsTheHistoryWithTheLastMessageAndAudience() {
        final UUID sender = UUID.randomUUID();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID firstMessageId = UUID.randomUUID();
        final UUID secondMessageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage firstMessage = new ChatBroadcastMessage(firstMessageId, campaignId,
                "first", NOW.minusSeconds(60), 2);
        final ChatBroadcastMessage secondMessage = new ChatBroadcastMessage(secondMessageId, campaignId,
                "second", NOW, 2);
        secondMessage.updateCounts(1, 1);
        final ChatBroadcastRecipient firstRow = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, first, course);
        final ChatBroadcastRecipient secondRow = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, second, course);
        when(campaigns.findBySenderIdOrderByCreatedAtDesc(any(), any()))
                .thenReturn(new PageImpl<>(List.of(campaign)));
        when(messages.findByBroadcastIdInOrderBySentAtDescIdDesc(any()))
                .thenReturn(List.of(secondMessage, firstMessage));
        when(recipients.findByBroadcastIdIn(any())).thenReturn(List.of(firstRow, secondRow));
        when(cipher.decrypt("second", ChatBroadcast.contentContext(campaignId)))
                .thenReturn("Segundo aviso");
        when(courses.findAllById(any())).thenReturn(List.of(new CourseProjection(course, Organizations.ORG_A,
                CourseStatus.ACTIVE, NOW, null, "Curso")));

        final BroadcastPage page = service.history(sender, 0, 20);

        assertEquals(1, page.content().size());
        final BroadcastSummary summary = page.content().get(0);
        assertEquals(2, summary.messageCount());
        assertEquals(2, summary.recipientCount());
        assertEquals("Segundo aviso", summary.lastMessage().body());
        assertEquals(1, summary.lastMessage().sentCount());
        assertEquals(1, summary.lastMessage().failedCount());
        assertEquals(List.of("Curso"), summary.courseNames());
    }

    @Test
    void appendMarksAnArchivedAudienceAsNotEligible() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID firstMessageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage firstMessage = new ChatBroadcastMessage(firstMessageId, campaignId,
                "encrypted", NOW.minusSeconds(60), 1);
        final ChatBroadcastRecipient row = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, recipient, course);
        when(campaigns.findById(campaignId)).thenReturn(Optional.of(campaign));
        when(messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId))
                .thenReturn(Optional.of(firstMessage));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(firstMessageId)).thenReturn(List.of(row));
        when(courses.findById(course)).thenReturn(Optional.of(new CourseProjection(course, Organizations.ORG_A,
                CourseStatus.ARCHIVED, NOW, null, "Curso")));
        when(messages.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final BroadcastMessageResponse response = service.appendMessage(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, campaignId, new AppendBroadcastMessageRequest("Segundo aviso"));

        assertEquals(0, response.sentCount());
        assertEquals(1, response.failedCount());
        assertEquals(ChatBroadcastService.FAILURE_NOT_ELIGIBLE, response.recipients().get(0).error());
        verify(sendMessages, never()).send(any());
    }

    @Test
    void aFailedRecipientNeverExposesTheInternalExceptionMessage() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID room = UUID.randomUUID();
        activeCourse(course);
        activeMembership(course, sender);
        activeMembership(course, recipient);
        when(audience.roleOf(any())).thenReturn(ParticipantRole.STUDENT);
        when(conversations.open(any(), any(), any(), eq(Organizations.ORG_A))).thenReturn(new ConversationResponse(room,
                RoomKind.STUDENT_TEACHER, course, RoomAccess.OPEN, true, null, List.of()));
        when(sendMessages.send(any())).thenThrow(new RuntimeException("secret SQL detail"));
        when(cipher.encrypt(any(), any())).thenReturn("encrypted");
        when(campaigns.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(messages.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final BroadcastResponse response = service.broadcast(sender, ParticipantRole.PROFESSOR, Organizations.ORG_A,
                new CreateBroadcastRequest("Aviso", "Hola",
                        List.of(new BroadcastRecipientRequest(recipient, course))));

        assertEquals(1, response.message().failedCount());
        assertEquals(ChatBroadcastService.FAILURE_SEND, response.message().recipients().get(0).error());
    }
    @Test
    void doesNotPersistAnAppendedMessageWhenModerationBlocksIt() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID firstMessageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage firstMessage = new ChatBroadcastMessage(firstMessageId, campaignId,
                "encrypted", NOW.minusSeconds(60), 1);
        final ChatBroadcastRecipient row = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, recipient, course);
        when(campaigns.findById(campaignId)).thenReturn(Optional.of(campaign));
        when(messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId))
                .thenReturn(Optional.of(firstMessage));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(firstMessageId))
                .thenReturn(List.of(row));
        doThrow(new BroadcastModerationRejectedException("blocked")).when(moderationGate)
                .requireTextApproved(any(), any());

        assertThrows(BroadcastModerationRejectedException.class, () -> service.appendMessage(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, campaignId,
                new AppendBroadcastMessageRequest("Texto bloqueado")));

        verify(messages, never()).save(any());
        verify(sendMessages, never()).send(any());
    }

    @Test
    void readsTheCampaignAudienceAndDeletesOnlyThatCampaign() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID firstMessageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage firstMessage = new ChatBroadcastMessage(firstMessageId, campaignId,
                "encrypted", NOW.minusSeconds(60), 1);
        final ChatBroadcastRecipient row = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                firstMessageId, recipient, course);
        when(campaigns.findById(campaignId)).thenReturn(Optional.of(campaign));
        when(messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId))
                .thenReturn(Optional.of(firstMessage));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(firstMessageId))
                .thenReturn(List.of(row));
        when(messages.countByBroadcastId(campaignId)).thenReturn(2L);
        when(courses.findAllById(any())).thenReturn(List.of(new CourseProjection(course, Organizations.ORG_A,
                CourseStatus.ACTIVE, NOW, null, "Curso")));

        final BroadcastDetail detail = service.detail(sender, campaignId);
        service.delete(sender, campaignId);

        assertEquals(1, detail.recipientCount());
        assertEquals(2L, detail.messageCount());
        assertEquals(List.of("Curso"), detail.courseNames());
        assertEquals(recipient, detail.recipients().get(0).userId());
        verify(campaigns).delete(campaign);
    }

    @Test
    void doesNotPersistTheCampaignWhenModerationBlocksIt() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        activeCourse(course);
        activeMembership(course, sender);
        activeMembership(course, recipient);
        doThrow(new BroadcastModerationRejectedException("blocked")).when(moderationGate)
                .requireTextApproved(any(), any());

        assertThrows(BroadcastModerationRejectedException.class, () -> service.broadcast(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, new CreateBroadcastRequest("Aviso", "Texto bloqueado",
                        List.of(new BroadcastRecipientRequest(recipient, course)))));

        verify(campaigns, never()).save(any());
        verify(messages, never()).save(any());
        verify(sendMessages, never()).send(any());
    }

    @Test
    void aCreateThatLosesTheRaceForItsKeyIsAConflictAndSendsNothing() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        activeCourse(course);
        activeMembership(course, sender);
        activeMembership(course, recipient);
        when(cipher.encrypt(any(), any())).thenReturn("encrypted");
        // Nothing is stored when the request starts; by the time its insert is rejected, the other
        // request's campaign is.
        final ChatBroadcast winner = new ChatBroadcast(UUID.randomUUID(), sender, "Aviso", NOW, "create:key");
        when(campaigns.findBySenderIdAndRequestId(sender, "create:key"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(campaigns.save(any())).thenThrow(new DataIntegrityViolationException("uq_chat_broadcast_sender_request"));

        final BroadcastRequestInProgressException conflict = assertThrows(BroadcastRequestInProgressException.class,
                () -> service.broadcast(sender, ParticipantRole.PROFESSOR, Organizations.ORG_A,
                        new CreateBroadcastRequest("Aviso", "Hola",
                                List.of(new BroadcastRecipientRequest(recipient, course))), "key"));

        assertEquals(HttpStatus.CONFLICT, conflict.status());
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_CHAT_SEND_IN_PROGRESS, conflict.code());
        verify(sendMessages, never()).send(any());
        verify(recipients, never()).save(any());
    }

    @Test
    void anIntegrityFailureThatIsNotAKeyCollisionStaysWhatItIs() {
        final UUID sender = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        activeCourse(course);
        activeMembership(course, sender);
        activeMembership(course, recipient);
        when(cipher.encrypt(any(), any())).thenReturn("encrypted");
        when(campaigns.findBySenderIdAndRequestId(any(), any())).thenReturn(Optional.empty());
        when(campaigns.save(any())).thenThrow(new DataIntegrityViolationException("some other constraint"));
        final CreateBroadcastRequest request = new CreateBroadcastRequest("Aviso", "Hola",
                List.of(new BroadcastRecipientRequest(recipient, course)));

        // With a key but no stored row, and with no key at all: a real bug is not dressed up as a retry.
        assertThrows(DataIntegrityViolationException.class, () -> service.broadcast(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, request, "key"));
        assertThrows(DataIntegrityViolationException.class, () -> service.broadcast(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, request));
        verify(sendMessages, never()).send(any());
    }

    @Test
    void anAppendThatLosesTheRaceForItsKeyIsAConflictAndSendsNothing() {
        final UUID sender = UUID.randomUUID();
        final UUID first = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID campaignId = UUID.randomUUID();
        final UUID firstMessageId = UUID.randomUUID();
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, sender, "Aviso", NOW);
        final ChatBroadcastMessage firstMessage = new ChatBroadcastMessage(firstMessageId, campaignId,
                "encrypted", NOW.minusSeconds(60), 1);
        final ChatBroadcastMessage winner = new ChatBroadcastMessage(UUID.randomUUID(), campaignId, "encrypted",
                NOW, 1, "append:key");
        when(campaigns.findById(campaignId)).thenReturn(Optional.of(campaign));
        when(messages.findByBroadcastIdAndRequestId(campaignId, "append:key"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId)).thenReturn(Optional.of(firstMessage));
        when(recipients.findByBroadcastMessageIdOrderByUserIdAsc(firstMessageId)).thenReturn(List.of(
                new ChatBroadcastRecipient(UUID.randomUUID(), campaignId, firstMessageId, first, course)));
        when(cipher.encrypt(any(), any())).thenReturn("encrypted");
        when(messages.save(any())).thenThrow(new DataIntegrityViolationException("uq_chat_broadcast_message_request"));

        assertThrows(BroadcastRequestInProgressException.class, () -> service.appendMessage(sender,
                ParticipantRole.PROFESSOR, Organizations.ORG_A, campaignId,
                new AppendBroadcastMessageRequest("Segundo"), "key"));

        verify(sendMessages, never()).send(any());
    }

    private void activeCourse(final UUID courseId) {
        when(courses.findById(courseId)).thenReturn(Optional.of(new CourseProjection(courseId, Organizations.ORG_A,
                CourseStatus.ACTIVE, NOW, null, "Curso")));
    }

    private void activeMembership(final UUID courseId, final UUID userId) {
        when(memberships.findByCourseIdAndUserId(courseId, userId)).thenReturn(Optional.of(
                new CourseMembershipProjection(courseId, userId, ParticipantRole.STUDENT, NOW)));
    }

    private static ChatMessage message(final UUID channelId) {
        final ChatMessage message = mock(ChatMessage.class);
        when(message.getChannelId()).thenReturn(channelId);
        when(message.getId()).thenReturn(UUID.randomUUID());
        return message;
    }
}

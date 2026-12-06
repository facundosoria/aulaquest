package com.utn.socialnotifications.chat.request;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.directory.UserNotFoundException;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.SendOutcome;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class MessageRequestServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-22T10:00:00Z");
    private static final Duration WEEK = Duration.ofDays(7);

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID channelId = UUID.randomUUID();
    private final UUID messageId = UUID.randomUUID();

    private MessageRequestRepository requests;
    private DirectRooms rooms;
    private RequestAudience audience;
    private SendMessageUseCase sender;
    private ChatBellNotifier bell;
    private ChatUserBlockRepository blocks;
    private ChatMessage stored;
    private MessageRequestService service;

    @BeforeEach
    void setUp() {
        requests = mock(MessageRequestRepository.class);
        rooms = mock(DirectRooms.class);
        audience = mock(RequestAudience.class);
        sender = mock(SendMessageUseCase.class);
        bell = mock(ChatBellNotifier.class);
        blocks = mock(ChatUserBlockRepository.class);
        stored = mock(ChatMessage.class);
        when(stored.getId()).thenReturn(messageId);
        when(stored.getContent()).thenReturn("Hola, ¿me pasás el apunte?");
        when(stored.getModerationStatus()).thenReturn(ModerationStatus.ALLOWED);
        when(sender.submit(any())).thenReturn(new SendOutcome(stored, false));
        when(requests.save(any())).thenAnswer(call -> call.getArgument(0));
        when(requests.markNotified(any(), any())).thenReturn(1);
        when(audience.folderOf(ana, bruno)).thenReturn(MessageRequestFolder.INBOX);
        when(audience.nameOf(ana)).thenReturn("Ana Gómez");
        when(audience.sharedCourseNames(ana, bruno)).thenReturn(List.of("Programación I"));
        final OrganizationContext organizations = mock(OrganizationContext.class);
        when(organizations.currentOrganizationId()).thenReturn(Organizations.ORG_A);
        service = new MessageRequestService(requests, rooms, audience, sender, bell,
                Clock.fixed(NOW, ZoneOffset.UTC), blocks, organizations);
    }

    @Test
    void writingToOneselfIsRefused() {
        assertThrows(ConversationDeniedException.class,
                () -> service.write(ana, ParticipantRole.STUDENT, ana, "hola", null));
    }

    @Test
    void writingToSomebodyBlockedInEitherDirectionIsRefused() {
        when(blocks.existsActiveBetween(ana, bruno)).thenReturn(true);

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> service.write(ana, ParticipantRole.STUDENT, bruno, "hola", null));
        assertEquals(DenialReason.PEER_BLOCKED, denied.reason());
        verify(rooms, never()).create(any(), any(), any());
    }

    @Test
    void writingToSomebodyOutsideTheDirectoryIsRefused() {
        doThrow(new UserNotFoundException()).when(audience).requireListed(bruno);

        assertThrows(UserNotFoundException.class, () -> service.write(ana, ParticipantRole.STUDENT, bruno, "hola", null));
        verify(rooms, never()).create(any(), any(), any());
    }

    @Test
    void theFirstMessageOpensARoomWithOnlyTheRequesterAndRings() {
        final ChatChannel channel = newRoom();

        final MessageRequestOutcome outcome = service.write(ana, ParticipantRole.STUDENT, bruno, "hola", "c-1");

        verify(rooms).join(channel.getId(), ana, ParticipantRole.STUDENT);
        verify(rooms, never()).join(channel.getId(), bruno, ParticipantRole.STUDENT);
        final ArgumentCaptor<SendMessageCommand> command = ArgumentCaptor.forClass(SendMessageCommand.class);
        verify(sender).submit(command.capture());
        assertEquals(ana, command.getValue().senderId());
        assertEquals("c-1", command.getValue().clientMessageId());
        assertEquals(MessageRequestStatus.PENDING, outcome.status());
        assertEquals(messageId, outcome.messageId());
        verify(bell).notifyMessageRequest(Organizations.ORG_A, bruno, "Ana Gómez", List.of("Programación I"));
    }

    @Test
    void aRequestToSpamDoesNotRing() {
        when(audience.folderOf(ana, bruno)).thenReturn(MessageRequestFolder.SPAM);
        newRoom();

        service.write(ana, ParticipantRole.STUDENT, bruno, "hola", null);

        verify(bell, never()).notifyMessageRequest(any(), any(), any(), any());
    }

    @Test
    void aFirstMessageModerationStillEvaluatesDoesNotRing() {
        when(stored.getModerationStatus()).thenReturn(ModerationStatus.PENDING);
        newRoom();

        service.write(ana, ParticipantRole.STUDENT, bruno, "hola", null);

        verify(bell, never()).notifyMessageRequest(any(), any(), any(), any());
    }

    @Test
    void aSecondMessageBeforeTheAnswerIsRefused() {
        existing(withFirstMessage(request()));

        assertThrows(RequestPendingException.class, () -> service.write(ana, ParticipantRole.STUDENT, bruno, "¿?", null));
        verify(sender, never()).submit(any());
    }

    @Test
    void aBlockedFirstMessageCanBeReplacedByAnother() {
        existing(request());

        final MessageRequestOutcome outcome = service.write(ana, ParticipantRole.STUDENT, bruno, "otra vez", null);

        assertEquals(messageId, outcome.messageId());
        assertEquals(MessageRequestStatus.PENDING, outcome.status());
    }

    @Test
    void aDeclinedRequestIsRefusedAsDeclinedUntilTheCooldownEnds() {
        final MessageRequest declined = withFirstMessage(request());
        declined.decline(NOW.minus(Duration.ofDays(1)));
        existing(declined);

        assertThrows(RequestDeclinedException.class, () -> service.write(ana, ParticipantRole.STUDENT, bruno, "¿?", null));
    }

    @Test
    void afterTheCooldownTheRequesterMayAskAgain() {
        final MessageRequest declined = withFirstMessage(request());
        declined.decline(NOW.minus(WEEK));
        existing(declined);

        final MessageRequestOutcome outcome = service.write(ana, ParticipantRole.STUDENT, bruno, "¿y ahora?", null);

        assertEquals(MessageRequestStatus.PENDING, outcome.status());
        assertEquals(messageId, declined.getFirstMessageId());
        assertEquals(NOW, declined.getRequestedAt());
    }

    @Test
    void writingBackAcceptsTheOtherPersonsRequest() {
        final MessageRequest theirs = withFirstMessage(request());
        existing(theirs);

        final MessageRequestOutcome outcome = service.write(bruno, ParticipantRole.PROFESSOR, ana, "¡claro!", null);

        verify(rooms).join(channelId, bruno, ParticipantRole.PROFESSOR);
        assertEquals(MessageRequestStatus.ACCEPTED, outcome.status());
        verify(sender).submit(any());
    }

    @Test
    void anAcceptedRoomTakesPlainMessages() {
        final MessageRequest accepted = withFirstMessage(request());
        accepted.accept(NOW);
        existing(accepted);

        final MessageRequestOutcome outcome = service.write(ana, ParticipantRole.STUDENT, bruno, "gracias", null);

        assertEquals(MessageRequestStatus.ACCEPTED, outcome.status());
        verify(bell, never()).notifyMessageRequest(any(), any(), any(), any());
    }

    @Test
    void theRecipientAcceptsAndJoinsTheRoom() {
        final MessageRequest request = withFirstMessage(request());
        when(requests.findById(request.getId())).thenReturn(Optional.of(request));
        when(audience.roleOf(bruno)).thenReturn(ParticipantRole.PROFESSOR);

        final MessageRequestOutcome outcome = service.accept(bruno, request.getId());

        verify(rooms).join(channelId, bruno, ParticipantRole.PROFESSOR);
        assertEquals(MessageRequestStatus.ACCEPTED, outcome.status());
        assertEquals(channelId, outcome.channelId());
    }

    @Test
    void nobodyButTheRecipientFindsTheRequest() {
        final MessageRequest request = request();
        when(requests.findById(request.getId())).thenReturn(Optional.of(request));

        assertThrows(MessageRequestNotFoundException.class, () -> service.accept(ana, request.getId()));
        assertThrows(MessageRequestNotFoundException.class, () -> service.decline(ana, request.getId()));
    }

    @Test
    void declineTellsTheRequesterOnceAndAnAcceptedRequestStays() {
        final MessageRequest request = withFirstMessage(request());
        when(requests.findById(request.getId())).thenReturn(Optional.of(request));
        when(audience.nameOf(bruno)).thenReturn("Bruno Paz");

        service.decline(bruno, request.getId());
        service.decline(bruno, request.getId());

        assertEquals(MessageRequestStatus.DECLINED, request.getStatus());
        verify(bell, times(1)).notifyMessageRequestDeclined(Organizations.ORG_A, ana, "Bruno Paz");
        request.accept(NOW);
        assertThrows(MessageRequestDecidedException.class, () -> service.decline(bruno, request.getId()));
        verify(bell, times(1)).notifyMessageRequestDeclined(any(), any(), any());
    }

    @Test
    void theRequesterIsToldOnlyAfterTheDeclineCommits() {
        final MessageRequest request = withFirstMessage(request());
        when(requests.findById(request.getId())).thenReturn(Optional.of(request));
        when(audience.nameOf(bruno)).thenReturn("Bruno Paz");
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.decline(bruno, request.getId());

            verify(bell, never()).notifyMessageRequestDeclined(any(), any(), any());
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(bell).notifyMessageRequestDeclined(Organizations.ORG_A, ana, "Bruno Paz");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void aDeclineThatRollsBackTellsNobody() {
        final MessageRequest request = withFirstMessage(request());
        when(requests.findById(request.getId())).thenReturn(Optional.of(request));
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.decline(bruno, request.getId());
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(bell, never()).notifyMessageRequestDeclined(any(), any(), any());
    }

    private ChatChannel newRoom() {
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getId()).thenReturn(channelId);
        when(rooms.find(ana, bruno)).thenReturn(Optional.empty());
        when(rooms.create(ana, bruno, Organizations.ORG_A)).thenReturn(channel);
        return channel;
    }

    private void existing(final MessageRequest request) {
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getId()).thenReturn(channelId);
        when(rooms.find(any(), any())).thenReturn(Optional.of(channel));
        when(requests.findByChannelId(channelId)).thenReturn(Optional.of(request));
    }

    private MessageRequest request() {
        return new MessageRequest(UUID.randomUUID(), channelId, ana, bruno, MessageRequestFolder.INBOX,
                NOW.minus(Duration.ofDays(30)));
    }

    private static MessageRequest withFirstMessage(final MessageRequest request) {
        request.attachFirstMessage(UUID.randomUUID());
        return request;
    }
}

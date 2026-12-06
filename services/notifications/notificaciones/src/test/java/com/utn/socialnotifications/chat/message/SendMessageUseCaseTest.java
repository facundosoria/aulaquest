package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.message.thread.ReplyRejectedException;
import com.utn.socialnotifications.chat.message.thread.ReplyRejection;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadStage;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageMention;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.service.ChatMessageEventPublisher;
import com.utn.socialnotifications.chat.service.ConversationService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class SendMessageUseCaseTest {

    private static final UUID ROOM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID PARENT = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-10-02T12:00:00Z");

    private ConversationService conversations;
    private ModerationPort moderation;
    private MessageWriter writer;
    private ThreadStage thread;
    private MessageFanout fanout;
    private ChatMessageEventPublisher publisher;
    private SendMessageUseCase useCase;
    private SimpleMeterRegistry registry;
    private ChatMessageMentionRepository mentionRepository;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        mentionRepository = mock(ChatMessageMentionRepository.class);
        conversations = mock(ConversationService.class);
        moderation = mock(ModerationPort.class);
        writer = mock(MessageWriter.class);
        thread = mock(ThreadStage.class);
        fanout = mock(MessageFanout.class);
        publisher = mock(ChatMessageEventPublisher.class);
        when(moderation.moderate(any(), any(), any(), any(), any())).thenReturn(ModerationVerdict.PASS);
        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);
        when(thread.require(any(), any(), any(), any())).thenReturn(ThreadContext.empty());
        when(writer.write(any(NewMessage.class))).thenAnswer(call -> storedFrom(call.getArgument(0)));
        useCase = build(List.of(ctx -> Optional.empty()));
    }

    @Test
    void anAllowedMessageIsModeratedStoredAndThenHandedToTheFanouts() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "hello"));

        InOrder order = inOrder(moderation, thread, writer, fanout);
        order.verify(thread).require(eq(ROOM), eq(null), eq(ReplyType.DIRECT), eq(NOW));
        order.verify(moderation).moderate(any(), eq(COURSE), eq(SENDER), eq("hello"), any());
        order.verify(writer).write(any(NewMessage.class));
        order.verify(fanout).delivered(sent);
        verify(fanout, never()).blocked(any());
        verify(moderation).persistPendingIncident(sent.getId());
        assertEquals(ROOM, sent.getChannelId());
        assertEquals(SENDER, sent.getAuthorId());
        assertEquals("hello", sent.getContent());
        assertEquals(NOW, sent.getCreatedAt());
        assertEquals(ModerationStatus.ALLOWED, sent.getModerationStatus());
    }

    @Test
    void theMessageIdIsGeneratedBeforeModerationAndIsTheOneStored() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        ArgumentCaptor<UUID> moderatedId = ArgumentCaptor.forClass(UUID.class);

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "hello"));

        verify(moderation).moderate(moderatedId.capture(), eq(COURSE), eq(SENDER), eq("hello"), any());
        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertNotNull(sent.getId());
        assertEquals(moderatedId.getValue(), stored.getValue().id());
        assertEquals(stored.getValue().id(), sent.getId());
    }

    @Test
    void aMessageBlockedByModerationIsStoredAsBlockedSoItCanBeAppealed() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), any(), any(), eq("bad"), any())).thenReturn(ModerationVerdict.BLOCKED);

        MessageBlockedException blocked = assertThrows(MessageBlockedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "bad")));

        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertEquals(ModerationStatus.BLOCKED, stored.getValue().status());
        assertEquals(stored.getValue().id(), blocked.messageId());
        assertEquals(ROOM, blocked.channelId());
        verify(publisher).publishBlocked(any(ChatMessage.class));
        assertEquals(1.0D, registry.get(ChatNotificationMetrics.SUPPRESSED_MODERATION)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "course_group")
                .tag(ChatNotificationMetrics.TAG_DECISION, ChatNotificationMetrics.DECISION_BLOCKED_DISCARDED)
                .counter().count());
    }

    @Test
    void aBlockedMessageCarriesClientCorrelationIdentifierWhenValidUuid() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), any(), any(), eq("bad"), any())).thenReturn(ModerationVerdict.BLOCKED);
        String clientUuid = UUID.randomUUID().toString();
        when(writer.findReplay(ROOM, SENDER, clientUuid)).thenReturn(Optional.empty());

        MessageBlockedException blocked = assertThrows(MessageBlockedException.class,
                () -> useCase.submit(new SendMessageCommand(ROOM, SENDER, "bad", clientUuid)));

        assertEquals(UUID.fromString(clientUuid), blocked.clientMessageId());
    }

    @Test
    void aBlockedMessageIsNeverDeliveredToTheRoomButTheFanoutsAreToldItWasBlocked() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), any(), any(), eq("bad"), any())).thenReturn(ModerationVerdict.BLOCKED);

        assertThrows(MessageBlockedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "bad")));

        verify(fanout, never()).delivered(any());
        verify(fanout).blocked(any(ChatMessage.class));
    }

    @Test
    void anEvaluatorThatDoesNotAnswerStoresTheMessageAsPendingAndKeepsItOutOfTheRoom() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), any(), any(), eq("slow"), any())).thenReturn(ModerationVerdict.DEFERRED);

        SendOutcome outcome = useCase.submit(new SendMessageCommand(ROOM, SENDER, "slow"));

        assertEquals(ModerationStatus.PENDING, outcome.message().getModerationStatus());
        assertTrue(outcome.pending());
        assertFalse(outcome.replayed());
        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertEquals(ModerationStatus.PENDING, stored.getValue().status());
        verify(fanout, never()).delivered(any());
        verify(fanout, never()).blocked(any());
        assertEquals(1.0D, registry.get(ChatNotificationMetrics.SUPPRESSED_MODERATION)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "course_group")
                .tag(ChatNotificationMetrics.TAG_DECISION, ChatNotificationMetrics.DECISION_PENDING_RETAINED)
                .counter().count());
    }

    @Test
    void aMessageModerationLeftOutNeverReachesDelivered() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), any(), any(), eq("held"), any())).thenReturn(ModerationVerdict.DEFERRED);

        useCase.submit(new SendMessageCommand(ROOM, SENDER, "held"));

        verify(publisher, never()).publish(any());
        verify(fanout, never()).delivered(any());
    }

    @Test
    void aFailingFanoutDoesNotHideTheModerationRefusal() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), any(), any(), eq("bad"), any())).thenReturn(ModerationVerdict.BLOCKED);
        MessageFanout broken = mock(MessageFanout.class);
        doThrow(new IllegalStateException("kafka down")).when(broken).blocked(any());
        SendMessageUseCase withBrokenFanout = build(List.of(ctx -> Optional.empty()), List.of(broken));

        assertThrows(MessageBlockedException.class,
                () -> withBrokenFanout.send(new SendMessageCommand(ROOM, SENDER, "bad")));
    }

    @Test
    void theConversationAroundTheMessageIsHandedToModeration() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        ThreadContext specificContext = ThreadContext.empty();
        when(thread.require(any(), any(), any(), any())).thenReturn(specificContext);

        useCase.send(new SendMessageCommand(ROOM, SENDER, "hello"));

        verify(moderation).moderate(any(), eq(COURSE), eq(SENDER), eq("hello"), same(specificContext));
    }

    @Test
    void aRefusedSenderTouchesNeitherModerationNorTheStoreNorFanout() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(false));
        SendMessageUseCase refusing = build(List.of(ctx -> Optional.of(DenialReason.NOT_A_MEMBER)));

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> refusing.send(new SendMessageCommand(ROOM, SENDER, "hello")));

        assertEquals(DenialReason.NOT_A_MEMBER, denied.reason());
        verifyNoInteractions(moderation, writer, fanout, thread);
    }

    @Test
    void anEmptyRuleChainDeniesByDefault() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        SendMessageUseCase noRules = build(List.of());

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> noRules.send(new SendMessageCommand(ROOM, SENDER, "hello")));

        assertEquals(DenialReason.NO_RULES, denied.reason());
        verifyNoInteractions(moderation, writer, fanout);
    }

    @Test
    void aDirectMessageBetweenStudentsSkipsModerationAndIsDeliveredAsAllowed() {
        when(conversations.access(ROOM, SENDER)).thenReturn(
                new ConversationResponse(ROOM, RoomKind.STUDENT_PAIR, null, RoomAccess.OPEN, true, null, List.of(SENDER)));

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "hello"));

        verifyNoInteractions(moderation);
        assertEquals(ModerationStatus.ALLOWED, sent.getModerationStatus());
        verify(fanout).delivered(sent);
    }

    @Test
    void aCourseLessDirectAndAFriendGroupSkipModeration() {
        when(conversations.access(ROOM, SENDER)).thenReturn(
                new ConversationResponse(ROOM, RoomKind.DIRECT, null, RoomAccess.OPEN, true, null, List.of(SENDER)));
        useCase.send(new SendMessageCommand(ROOM, SENDER, "hola"));
        verifyNoInteractions(moderation);

        when(conversations.access(ROOM, SENDER)).thenReturn(
                new ConversationResponse(ROOM, RoomKind.FRIEND_GROUP, null, RoomAccess.OPEN, true, null, List.of(SENDER)));
        useCase.send(new SendMessageCommand(ROOM, SENDER, "hola"));
        verifyNoInteractions(moderation);
    }

    @Test
    void aGroupSendPassesCourseAndSenderToModeration() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(moderation.moderate(any(), eq(COURSE), eq(SENDER), eq("hello"), any()))
                .thenReturn(ModerationVerdict.PASS);

        useCase.send(new SendMessageCommand(ROOM, SENDER, "hello"));

        verify(moderation).moderate(any(), eq(COURSE), eq(SENDER), eq("hello"), any());
    }

    @Test
    void aDeferredAllowedVerdictStoresAndDeliversThePendingMessage() {
        ChatMessage pending = stored(ModerationStatus.PENDING, null);
        when(writer.findById(pending.getId())).thenReturn(Optional.of(pending));

        Optional<ChatMessage> updated = useCase.applyDeferredAllowed(pending.getId());

        assertTrue(updated.isPresent());
        assertEquals(ModerationStatus.ALLOWED, pending.getModerationStatus());
        assertEquals(NOW, pending.getPublishedAt());
        verify(writer).saveAndFlush(pending);
        verify(fanout).delivered(pending);
    }

    @Test
    void aDeferredAllowedVerdictPublishesTheEventsOfThePendingMessageExactlyOnce() {
        ChatMessage pending = stored(ModerationStatus.PENDING, null);
        when(writer.findById(pending.getId())).thenReturn(Optional.of(pending));

        useCase.applyDeferredAllowed(pending.getId());

        verify(publisher, times(1)).publish(pending);
    }

    @Test
    void aDeferredAllowedVerdictForAnAlreadyResolvedMessageChangesAndPublishesNothing() {
        ChatMessage blocked = stored(ModerationStatus.BLOCKED, null);
        when(writer.findById(blocked.getId())).thenReturn(Optional.of(blocked));

        Optional<ChatMessage> result = useCase.applyDeferredAllowed(blocked.getId());

        assertTrue(result.isPresent());
        assertEquals(ModerationStatus.BLOCKED, blocked.getModerationStatus());
        verify(writer, never()).saveAndFlush(any());
        verifyNoInteractions(publisher, fanout);
    }

    @Test
    void aDeferredAllowedVerdictForAnUnknownMessagePublishesNothing() {
        UUID unknown = UUID.randomUUID();
        when(writer.findById(unknown)).thenReturn(Optional.empty());

        assertTrue(useCase.applyDeferredAllowed(unknown).isEmpty());

        verifyNoInteractions(publisher);
    }

    @Test
    void aDeferredBlockedOrExpiredVerdictAnnouncesTheBlockButNeverPublishesTheMessage() {
        ChatMessage first = stored(ModerationStatus.PENDING, null);
        ChatMessage second = stored(ModerationStatus.PENDING, null);
        when(writer.findById(first.getId())).thenReturn(Optional.of(first));
        when(writer.findById(second.getId())).thenReturn(Optional.of(second));

        useCase.applyDeferredBlocked(first.getId(), false);
        useCase.expireDeferred(second.getId());

        // The block is announced (publishBlocked), but nobody is told a message arrived (publish).
        verify(publisher, never()).publish(any());
        verify(publisher).publishBlocked(first);
        verify(publisher).publishBlocked(second);
    }

    @Test
    void aDeferredBlockedVerdictStoresRetainsAndBlocksThePendingMessage() {
        ChatMessage pending = stored(ModerationStatus.PENDING, null);
        when(writer.findById(pending.getId())).thenReturn(Optional.of(pending));

        Optional<ChatMessage> updated = useCase.applyDeferredBlocked(pending.getId(), true);

        assertTrue(updated.isPresent());
        assertEquals(ModerationStatus.BLOCKED, pending.getModerationStatus());
        assertTrue(pending.isRetained());
        verify(writer).saveAndFlush(pending);
        verify(publisher).publishBlocked(pending);
        verify(fanout).blocked(pending);
    }

    @Test
    void anExpiredDeferredVerdictStoresBlockedAndFansOutTheBlockOnly() {
        ChatMessage pending = stored(ModerationStatus.PENDING, null);
        when(writer.findById(pending.getId())).thenReturn(Optional.of(pending));

        Optional<ChatMessage> updated = useCase.expireDeferred(pending.getId());

        assertTrue(updated.isPresent());
        assertEquals(ModerationStatus.BLOCKED, pending.getModerationStatus());
        verify(writer).saveAndFlush(pending);
        verify(publisher).publishBlocked(pending);
        verify(fanout, never()).delivered(any());
        verify(fanout).blocked(pending);
    }

    @Test
    void aDeferredBlockOrExpiryForAnAlreadyResolvedMessageChangesAndPublishesNothing() {
        ChatMessage allowed = stored(ModerationStatus.ALLOWED, null);
        ChatMessage blocked = stored(ModerationStatus.BLOCKED, null);
        when(writer.findById(allowed.getId())).thenReturn(Optional.of(allowed));
        when(writer.findById(blocked.getId())).thenReturn(Optional.of(blocked));

        Optional<ChatMessage> blockedAgain = useCase.applyDeferredBlocked(allowed.getId(), true);
        Optional<ChatMessage> expiredAgain = useCase.expireDeferred(blocked.getId());

        assertTrue(blockedAgain.isPresent());
        assertTrue(expiredAgain.isPresent());
        assertEquals(ModerationStatus.ALLOWED, allowed.getModerationStatus());
        assertEquals(ModerationStatus.BLOCKED, blocked.getModerationStatus());
        assertFalse(allowed.isRetained());
        verify(writer, never()).saveAndFlush(any());
        verifyNoInteractions(publisher, fanout);
    }

    @Test
    void aRetriedSendOfAPendingMessageAnswersPendingAgainAndDoesNotRefuseIt() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        ChatMessage original = stored(ModerationStatus.PENDING, "c-1");
        when(writer.findReplay(ROOM, SENDER, "c-1")).thenReturn(Optional.of(original));

        SendOutcome outcome = useCase.submit(new SendMessageCommand(ROOM, SENDER, "hello", "c-1"));

        assertTrue(outcome.replayed());
        assertTrue(outcome.pending());
        verifyNoInteractions(moderation, fanout);
    }

    @Test
    void anUnknownRoomIsReportedAndNothingElseRuns() {
        when(conversations.access(ROOM, SENDER)).thenThrow(new ConversationNotFoundException());

        assertThrows(ConversationNotFoundException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "hello")));

        verifyNoInteractions(moderation, writer, fanout);
    }

    @Test
    void aFailingFanoutNeverUndoesTheStoreAndTheOthersStillRun() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        MessageFanout broken = mock(MessageFanout.class);
        MessageFanout healthy = mock(MessageFanout.class);
        doThrow(new IllegalStateException("kafka down")).when(broken).delivered(any());
        SendMessageUseCase resilient = build(List.of(ctx -> Optional.empty()), List.of(broken, healthy));

        ChatMessage sent = resilient.send(new SendMessageCommand(ROOM, SENDER, "hello"));

        verify(writer).write(any(NewMessage.class));
        verify(healthy).delivered(sent);
    }

    @Test
    void unsupportedContentIsRejectedBeforeModerationAndIsCounted() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        ContentRejectedException rejected = assertThrows(ContentRejectedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "data:image/png;base64,AAAA")));

        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, rejected.reason());
        verifyNoInteractions(moderation, writer, fanout);
        assertEquals(1.0, registry.counter("chat.message.rejected", "type", "UNSUPPORTED_CONTENT").count());
    }

    @Test
    void blankContentIsRejectedAndNothingIsStored() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        ContentRejectedException rejected = assertThrows(ContentRejectedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "   ")));

        assertEquals(ContentRejection.BLANK, rejected.reason());
        verifyNoInteractions(moderation, writer, fanout);
    }

    @Test
    void aRefusedSenderIsNeverInspectedSoContentErrorsAreNotLeakedToThem() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(false));
        SendMessageUseCase refusing = build(List.of(ctx -> Optional.of(DenialReason.NOT_A_MEMBER)));

        assertThrows(SendDeniedException.class,
                () -> refusing.send(new SendMessageCommand(ROOM, SENDER, "data:image/png;base64,AAAA")));

        assertEquals(0.0, registry.counter("chat.message.rejected", "type", "UNSUPPORTED_CONTENT").count());
    }

    @Test
    void aRetriedSendReturnsTheStoredMessageWithoutModeratingStoringOrAnnouncingAgain() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        ChatMessage original = stored(ModerationStatus.ALLOWED, "c-1");
        when(writer.findReplay(ROOM, SENDER, "c-1")).thenReturn(Optional.of(original));

        SendOutcome outcome = useCase.submit(new SendMessageCommand(ROOM, SENDER, "hello", "c-1"));

        assertTrue(outcome.replayed());
        assertSame(original, outcome.message());
        verifyNoInteractions(moderation, fanout, thread);
        verify(writer, never()).write(any(NewMessage.class));
    }

    @Test
    void aRetriedSendOfABlockedMessageIsRefusedAgainWithTheSameId() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        ChatMessage original = stored(ModerationStatus.BLOCKED, "c-1");
        when(writer.findReplay(ROOM, SENDER, "c-1")).thenReturn(Optional.of(original));

        MessageBlockedException blocked = assertThrows(MessageBlockedException.class,
                () -> useCase.submit(new SendMessageCommand(ROOM, SENDER, "bad", "c-1")));

        assertEquals(original.getId(), blocked.messageId());
        assertEquals(ROOM, blocked.channelId());
        verifyNoInteractions(moderation, fanout);
    }

    @Test
    void theFirstSendWithAClientIdStoresItAndIsNotAReplay() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(writer.findReplay(ROOM, SENDER, "c-1")).thenReturn(Optional.empty());

        SendOutcome outcome = useCase.submit(new SendMessageCommand(ROOM, SENDER, "hello", "c-1"));

        assertFalse(outcome.replayed());
        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertEquals("c-1", stored.getValue().clientMessageId());
        verify(fanout).delivered(outcome.message());
    }

    @Test
    void aSendWithoutAClientIdNeverLooksForAReplay() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        SendOutcome outcome = useCase.submit(new SendMessageCommand(ROOM, SENDER, "hello"));

        assertFalse(outcome.replayed());
        verify(writer, never()).findReplay(any(), any(), any());
    }

    @Test
    void aBlankClientIdIsTreatedAsNoClientId() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        SendOutcome outcome = useCase.submit(new SendMessageCommand(ROOM, SENDER, "hello", "  "));

        assertFalse(outcome.replayed());
        verify(writer, never()).findReplay(any(), any(), any());
    }

    @Test
    void aClientIdLongerThanTheColumnIsRefusedBeforeAnythingIsStored() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        String tooLong = "x".repeat(81);

        ContentRejectedException refused = assertThrows(ContentRejectedException.class,
                () -> useCase.submit(new SendMessageCommand(ROOM, SENDER, "hello", tooLong)));

        assertEquals(ContentRejection.INVALID_CLIENT_ID, refused.reason());
        verifyNoInteractions(moderation, fanout);
        verify(writer, never()).findReplay(any(), any(), any());
    }

    @Test
    void aRefusedSenderCannotProbeForReplays() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(false));
        SendMessageUseCase refusing = build(List.of(ctx -> Optional.of(DenialReason.NOT_A_MEMBER)));

        assertThrows(SendDeniedException.class,
                () -> refusing.submit(new SendMessageCommand(ROOM, SENDER, "hello", "c-1")));

        verify(writer, never()).findReplay(any(), any(), any());
    }

    @Test
    void aReplyIsStoredWithItsParentAndTheDefaultTypeOfAThreadReply() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        useCase.send(new SendMessageCommand(ROOM, SENDER, "answer", null, PARENT, null));

        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertEquals(PARENT, stored.getValue().parentMessageId());
        assertEquals(ReplyType.THREAD_REPLY, stored.getValue().replyType());
        verify(thread).require(ROOM, PARENT, ReplyType.THREAD_REPLY, NOW);
    }

    @Test
    void aQuoteKeepsItsType() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        useCase.send(new SendMessageCommand(ROOM, SENDER, "quoting", null, PARENT, "QUOTE"));

        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertEquals(ReplyType.QUOTE, stored.getValue().replyType());
    }

    @Test
    void aParentThatContradictsTheTypeFailsFastBeforeAnythingIsRead() {
        ReplyRejectedException refused = assertThrows(ReplyRejectedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "hello", null, PARENT, "DIRECT")));

        assertEquals(ReplyRejection.INVALID_REPLY, refused.reason());
        verifyNoInteractions(conversations, thread, moderation, writer, fanout);
    }

    @Test
    void aParentThatTheStageRefusesStopsTheSendBeforeModerationAndTheStore() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        when(thread.require(ROOM, PARENT, ReplyType.THREAD_REPLY, NOW))
                .thenThrow(new ReplyRejectedException(ReplyRejection.PARENT_NOT_FOUND));

        ReplyRejectedException refused = assertThrows(ReplyRejectedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "answer", null, PARENT, null)));

        assertEquals(ReplyRejection.PARENT_NOT_FOUND, refused.reason());
        verifyNoInteractions(moderation, writer, fanout);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aGroupMessageStoresTheMembersItMentionsWithIt() {
        UUID bruno = UUID.randomUUID();
        when(conversations.access(ROOM, SENDER)).thenReturn(new ConversationResponse(
                ROOM, RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN, true, null, List.of(SENDER, bruno)));

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "@Bruno mirá", null, null, null,
                List.of(bruno, UUID.randomUUID())));

        ArgumentCaptor<List<ChatMessageMention>> saved = ArgumentCaptor.forClass(List.class);
        verify(mentionRepository).saveAll(saved.capture());
        assertEquals(1, saved.getValue().size());
        assertEquals(sent.getId(), saved.getValue().get(0).getMessageId());
        assertEquals(bruno, saved.getValue().get(0).getMentionedUserId());
    }

    @Test
    void tooManyMentionsAreRefusedBeforeAnythingIsModeratedOrStored() {
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));
        List<UUID> many = java.util.stream.IntStream.rangeClosed(0, MentionStage.MAX_MENTIONS)
                .mapToObj(index -> UUID.randomUUID()).toList();

        ContentRejectedException refused = assertThrows(ContentRejectedException.class,
                () -> useCase.send(new SendMessageCommand(ROOM, SENDER, "hola", null, null, null, many)));

        assertEquals(ContentRejection.TOO_MANY_MENTIONS, refused.reason());
        verifyNoInteractions(moderation, writer, fanout, mentionRepository);
    }

    @Test
    void theAgentNeverMentionsAnybody() {
        UUID bruno = UUID.randomUUID();
        when(conversations.access(ROOM, SENDER)).thenReturn(new ConversationResponse(
                ROOM, RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN, true, null, List.of(SENDER, bruno)));
        when(writer.write(any(NewMessage.class))).thenAnswer(call -> {
            NewMessage message = call.getArgument(0);
            return ChatMessage.builder().id(message.id()).channelId(ROOM).author(SENDER, AuthorRole.AGENT)
                    .content(message.content()).moderationStatus(message.status()).createdAt(NOW).build();
        });

        useCase.send(new SendMessageCommand(ROOM, SENDER, "@Bruno", null, null, null, List.of(bruno)));

        verifyNoInteractions(mentionRepository);
    }

    @Test
    void withTheAgentOffAMentionIsAPlainMessage() {
        ContentGate gate = new ContentGate(new TextOnlyFilter(), new RejectionMetrics(registry));
        SendPrecheck precheck = new SendPrecheck(authorId -> { }, conversations,
                new AuthorizationChain(List.of(ctx -> Optional.empty())));
        MessageNotifications notifications = new MessageNotifications(List.of(fanout), publisher,
                new ChatNotificationMetrics(registry), new MentionStage(mentionRepository));
        useCase = new SendMessageUseCase(precheck, gate, thread, moderation, writer, notifications,
                Clock.fixed(NOW, ZoneOffset.UTC), new DefaultAgentInvocationLimiter(false));
        when(conversations.access(ROOM, SENDER)).thenReturn(room(true));

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "@agente hola"));

        ArgumentCaptor<NewMessage> stored = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(stored.capture());
        assertNull(stored.getValue().invocationId());
        assertNull(stored.getValue().retentionClass());
        assertEquals("@agente hola", sent.getContent());
    }

    private static ChatMessage storedFrom(final NewMessage message) {
        ChatMessage.Builder builder = ChatMessage.builder()
                .id(message.id())
                .channelId(message.channelId())
                .author(message.authorId(), AuthorRole.STUDENT)
                .content(message.content())
                .moderationStatus(message.status())
                .clientMessageId(message.clientMessageId())
                .createdAt(message.createdAt());
        if (message.retentionClass() != null) {
            builder.retentionClass(message.retentionClass());
        }
        if (message.invocationId() != null) {
            builder.invocationId(message.invocationId());
        }
        if (message.parentMessageId() != null) {
            builder.replyTo(message.parentMessageId(), message.replyType());
        }
        return builder.build();
    }

    private static ChatMessage stored(final ModerationStatus status, final String clientId) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(ROOM)
                .author(SENDER, AuthorRole.STUDENT)
                .content("hello")
                .moderationStatus(status)
                .clientMessageId(clientId)
                .createdAt(NOW)
                .build();
    }

    private SendMessageUseCase build(final List<AuthorizationRule> rules) {
        return build(rules, List.of(fanout));
    }

    private SendMessageUseCase build(final List<AuthorizationRule> rules, final List<MessageFanout> fanouts) {
        ContentGate gate = new ContentGate(new TextOnlyFilter(), new RejectionMetrics(registry));
        SendPrecheck precheck = new SendPrecheck(authorId -> { }, conversations, new AuthorizationChain(rules));
        MessageNotifications notifications = new MessageNotifications(fanouts, publisher,
                new ChatNotificationMetrics(registry), new MentionStage(mentionRepository));
        return new SendMessageUseCase(precheck, gate, thread, moderation, writer, notifications,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ConversationResponse room(final boolean canWrite) {
        return new ConversationResponse(
                ROOM, RoomKind.GROUP, COURSE, RoomAccess.OPEN, canWrite, null, List.of(SENDER));
    }
}

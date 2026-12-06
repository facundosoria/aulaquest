package com.utn.socialnotifications.chat.message.thread;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ThreadStageTest {

    private static final UUID CHANNEL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_CHANNEL = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID PARENT = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-10-04T12:00:00Z");

    private ChatMessageRepository messages;
    private ThreadContextProvider provider;
    private ThreadStage stage;

    @BeforeEach
    void setUp() {
        messages = mock(ChatMessageRepository.class);
        provider = mock(ThreadContextProvider.class);
        stage = new ThreadStage(messages, provider);
        when(provider.contextFor(any(), any(), any())).thenReturn(ThreadContext.empty());
    }

    // ---- shape: fail fast, no database ----

    @Test
    void noParentAndNoTypeIsADirectMessage() {
        assertEquals(ReplyType.DIRECT, ThreadStage.shapeOf(null, null));
    }

    @Test
    void aParentWithoutATypeIsAThreadReply() {
        assertEquals(ReplyType.THREAD_REPLY, ThreadStage.shapeOf(PARENT, null));
    }

    @Test
    void aParentWithAQuoteTypeIsAQuote() {
        assertEquals(ReplyType.QUOTE, ThreadStage.shapeOf(PARENT, "QUOTE"));
    }

    @Test
    void aBlankTypeCountsAsNoType() {
        assertEquals(ReplyType.DIRECT, ThreadStage.shapeOf(null, "  "));
    }

    @Test
    void aDirectMessageThatNamesAParentIsInconsistent() {
        assertInvalid(PARENT, "DIRECT");
    }

    @Test
    void aThreadReplyOrQuoteWithoutAParentIsInconsistent() {
        assertInvalid(null, "THREAD_REPLY");
        assertInvalid(null, "QUOTE");
    }

    @Test
    void aTypeThatDoesNotExistIsRefused() {
        assertInvalid(PARENT, "SHOUT");
        assertInvalid(PARENT, "thread_reply");
    }

    // ---- parent and context: stage 4 ----

    @Test
    void aDirectMessageGetsTheContextOfTheChannelAndNeverReadsAParent() {
        ThreadContext context = ThreadContext.of(java.util.List.of(), null);
        when(provider.contextFor(CHANNEL, null, NOW)).thenReturn(context);

        ThreadContext resolved = stage.require(CHANNEL, null, ReplyType.DIRECT, NOW);

        assertSame(context, resolved);
        verifyNoInteractions(messages);
    }

    @Test
    void aReplyToARootGetsTheContextOfThatThread() {
        when(messages.findById(PARENT)).thenReturn(Optional.of(parent(CHANNEL, null, ModerationStatus.ALLOWED)));

        stage.require(CHANNEL, PARENT, ReplyType.THREAD_REPLY, NOW);

        verify(provider).contextFor(CHANNEL, PARENT, NOW);
    }

    @Test
    void aParentThatDoesNotExistIsNotFound() {
        when(messages.findById(PARENT)).thenReturn(Optional.empty());

        assertEquals(ReplyRejection.PARENT_NOT_FOUND, rejected(ReplyType.THREAD_REPLY));
        verifyNoInteractions(provider);
    }

    @Test
    void aParentOfAnotherChannelIsReportedAsNotFoundSoItsIdCannotBeProbed() {
        when(messages.findById(PARENT)).thenReturn(Optional.of(parent(OTHER_CHANNEL, null, ModerationStatus.ALLOWED)));

        assertEquals(ReplyRejection.PARENT_NOT_FOUND, rejected(ReplyType.QUOTE));
    }

    @Test
    void aParentThatIsBlockedOrPendingIsNotFoundBecauseNobodyHasSeenIt() {
        when(messages.findById(PARENT)).thenReturn(Optional.of(parent(CHANNEL, null, ModerationStatus.BLOCKED)));
        assertEquals(ReplyRejection.PARENT_NOT_FOUND, rejected(ReplyType.THREAD_REPLY));

        when(messages.findById(PARENT)).thenReturn(Optional.of(parent(CHANNEL, null, ModerationStatus.PENDING)));
        assertEquals(ReplyRejection.PARENT_NOT_FOUND, rejected(ReplyType.QUOTE));
    }

    @Test
    void aThreadReplyToAReplyIsRefusedBecauseThreadsAreOneLevelDeep() {
        when(messages.findById(PARENT)).thenReturn(Optional.of(parent(CHANNEL, UUID.randomUUID(),
                ModerationStatus.ALLOWED)));

        assertEquals(ReplyRejection.NESTED_THREAD, rejected(ReplyType.THREAD_REPLY));
    }

    @Test
    void aQuoteMayQuoteAReply() {
        when(messages.findById(PARENT)).thenReturn(Optional.of(parent(CHANNEL, UUID.randomUUID(),
                ModerationStatus.ALLOWED)));

        stage.require(CHANNEL, PARENT, ReplyType.QUOTE, NOW);

        verify(provider).contextFor(CHANNEL, PARENT, NOW);
    }

    private ReplyRejection rejected(final ReplyType type) {
        return assertThrows(ReplyRejectedException.class, () -> stage.require(CHANNEL, PARENT, type, NOW)).reason();
    }

    private static void assertInvalid(final UUID parent, final String type) {
        ReplyRejectedException refused = assertThrows(ReplyRejectedException.class,
                () -> ThreadStage.shapeOf(parent, type));
        assertEquals(ReplyRejection.INVALID_REPLY, refused.reason());
    }

    private static ChatMessage parent(final UUID channel, final UUID itsParent, final ModerationStatus status) {
        ChatMessage.Builder builder = ChatMessage.builder()
                .id(PARENT)
                .channelId(channel)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content("parent")
                .moderationStatus(status)
                .createdAt(NOW);
        if (itsParent != null) {
            builder.replyTo(itsParent, ReplyType.THREAD_REPLY);
        }
        return builder.build();
    }
}

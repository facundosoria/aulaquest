package com.utn.socialnotifications.chat.pin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.audio.ChatAudioAttachment;
import com.utn.socialnotifications.chat.audio.ChatAudioAttachmentRepository;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.MessageNotFoundException;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.poll.ChatPoll;
import com.utn.socialnotifications.chat.poll.ChatPollRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pinning, unpinning and listing the pins of a course group. */
class ChatPinServiceFlowTest {

    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");

    private final ChatChannelPinRepository pins = mock(ChatChannelPinRepository.class);
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatPollRepository polls = mock(ChatPollRepository.class);
    private final ChatAudioAttachmentRepository audio = mock(ChatAudioAttachmentRepository.class);
    private final ChatChannelEventPublisher events = mock(ChatChannelEventPublisher.class);

    private final UUID channelId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    private ChatPinService service;

    private ChatChannel channel;

    @BeforeEach
    void setUp() {
        service = new ChatPinService(pins, channels, members, messages, Clock.fixed(NOW, ZoneOffset.UTC));
        service.setEvents(events);
        service.setPolls(polls);
        service.setAudio(audio);
        channel = mock(ChatChannel.class);
        when(channel.getType()).thenReturn(ChannelType.COURSE_GROUP);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findByIdForUpdate(channelId)).thenReturn(Optional.of(channel));
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)).thenReturn(true);
        when(pins.findByChannelIdOrderByPinnedAtDesc(channelId)).thenReturn(List.of());
    }

    @Test
    void pinsAMessageAndTellsTheRoom() {
        final ChatMessage message = message(ModerationStatus.ALLOWED);
        when(messages.findById(message.getId())).thenReturn(Optional.of(message));
        when(pins.findByChannelIdAndMessageId(channelId, message.getId())).thenReturn(Optional.empty());
        when(pins.countByChannelId(channelId)).thenReturn(0L);
        when(pins.findByChannelIdOrderByPinnedAtDesc(channelId)).thenReturn(List.of(pin(message.getId())));
        when(messages.findAllById(List.of(message.getId()))).thenReturn(List.of(message));

        final PinnedMessagesResponse response = service.pin(channelId, message.getId(), userId);

        verify(pins).save(any(ChatChannelPin.class));
        assertThat(response.pinnedMessages()).singleElement()
                .satisfies(p -> {
                    assertThat(p.id()).isEqualTo(message.getId());
                    assertThat(p.kind()).isEqualTo("TEXT");
                });
        verify(events).publishAfterCommit(eq(channelId), any());
    }

    @Test
    void pinningTwiceChangesNothing() {
        final ChatMessage message = message(ModerationStatus.ALLOWED);
        when(messages.findById(message.getId())).thenReturn(Optional.of(message));
        when(pins.findByChannelIdAndMessageId(channelId, message.getId()))
                .thenReturn(Optional.of(pin(message.getId())));

        service.pin(channelId, message.getId(), userId);

        verify(pins, never()).save(any());
        verify(events, never()).publishAfterCommit(any(), any());
    }

    @Test
    void aMessageThatIsNotShownCannotBePinned() {
        final ChatMessage blocked = message(ModerationStatus.BLOCKED);
        when(messages.findById(blocked.getId())).thenReturn(Optional.of(blocked));

        assertThrows(MessageNotFoundException.class, () -> service.pin(channelId, blocked.getId(), userId));
    }

    @Test
    void aMessageOfAnotherRoomCannotBePinned() {
        final ChatMessage elsewhere = ChatMessage.builder().id(UUID.randomUUID()).channelId(UUID.randomUUID())
                .author(userId, AuthorRole.STUDENT).content("hola").retentionClass(RetentionClass.SOCIAL)
                .moderationStatus(ModerationStatus.ALLOWED).createdAt(NOW).publishedAt(NOW).build();
        when(messages.findById(elsewhere.getId())).thenReturn(Optional.of(elsewhere));

        assertThrows(MessageNotFoundException.class, () -> service.pin(channelId, elsewhere.getId(), userId));
    }

    @Test
    void aMessageIsRequired() {
        assertThrows(InvalidChatRequestException.class, () -> service.pin(channelId, null, userId));
        assertThrows(InvalidChatRequestException.class, () -> service.unpin(channelId, null, userId));
    }

    @Test
    void onlyAWritableCourseGroupTakesPins() {
        when(channel.isWritable()).thenReturn(false);
        assertThrows(InvalidChatRequestException.class, () -> service.pin(channelId, UUID.randomUUID(), userId));

        when(channel.getType()).thenReturn(ChannelType.DIRECT);
        assertThrows(InvalidChatRequestException.class, () -> service.unpin(channelId, UUID.randomUUID(), userId));
        assertThrows(InvalidChatRequestException.class, () -> service.list(channelId, userId));
    }

    @Test
    void anUnknownRoomIsNotFound() {
        final UUID unknown = UUID.randomUUID();
        when(channels.findByIdForUpdate(unknown)).thenReturn(Optional.empty());
        when(channels.findById(unknown)).thenReturn(Optional.empty());

        assertThrows(ConversationNotFoundException.class, () -> service.pin(unknown, UUID.randomUUID(), userId));
        assertThrows(ConversationNotFoundException.class, () -> service.list(unknown, userId));
    }

    @Test
    void onlyMembersPinOrList() {
        final UUID stranger = UUID.randomUUID();

        assertThrows(ChannelAccessDeniedException.class, () -> service.pin(channelId, UUID.randomUUID(), stranger));
        assertThrows(ChannelAccessDeniedException.class, () -> service.list(channelId, stranger));
    }

    @Test
    void unpinsAndTellsTheRoom() {
        final UUID messageId = UUID.randomUUID();

        final PinnedMessagesResponse response = service.unpin(channelId, messageId, userId);

        verify(pins).deleteByChannelIdAndMessageId(channelId, messageId);
        assertThat(response.pinnedMessages()).isEmpty();
        verify(events).publishAfterCommit(eq(channelId), any());
    }

    @Test
    void withoutAPublisherTheChangeIsStillSaved() {
        final ChatPinService quiet = new ChatPinService(pins, channels, members, messages,
                Clock.fixed(NOW, ZoneOffset.UTC));

        quiet.unpin(channelId, UUID.randomUUID(), userId);

        verify(events, never()).publishAfterCommit(any(), any());
    }

    @Test
    void listsPollsAudiosAndTextsAndSkipsMessagesThatAreGone() {
        final ChatMessage poll = message(ModerationStatus.ALLOWED);
        final ChatMessage voice = message(ModerationStatus.ALLOWED);
        final ChatMessage text = message(ModerationStatus.ALLOWED);
        final UUID gone = UUID.randomUUID();
        when(pins.findByChannelIdOrderByPinnedAtDesc(channelId)).thenReturn(List.of(pin(poll.getId()),
                pin(voice.getId()), pin(gone), pin(text.getId())));
        when(messages.findAllById(any())).thenReturn(List.of(poll, voice, text));
        when(polls.findByMessageId(any())).thenReturn(Optional.empty());
        when(polls.findByMessageId(poll.getId())).thenReturn(Optional.of(mock(ChatPoll.class)));
        when(audio.findByMessageId(any())).thenReturn(Optional.empty());
        when(audio.findByMessageId(voice.getId())).thenReturn(Optional.of(mock(ChatAudioAttachment.class)));

        final PinnedMessagesResponse response = service.list(channelId, userId);

        assertThat(response.pinnedMessages()).extracting(PinnedMessageResponse::kind)
                .containsExactly("POLL", "AUDIO", "TEXT");
    }

    @Test
    void withoutPollsOrAudiosEveryPinIsText() {
        final ChatPinService plain = new ChatPinService(pins, channels, members, messages,
                Clock.fixed(NOW, ZoneOffset.UTC));
        final ChatMessage message = message(ModerationStatus.ALLOWED);
        when(pins.findByChannelIdOrderByPinnedAtDesc(channelId)).thenReturn(List.of(pin(message.getId())));
        when(messages.findAllById(any())).thenReturn(List.of(message));

        assertThat(plain.list(channelId, userId).pinnedMessages()).extracting(PinnedMessageResponse::kind)
                .containsExactly("TEXT");
    }

    private ChatMessage message(final ModerationStatus status) {
        return ChatMessage.builder().id(UUID.randomUUID()).channelId(channelId)
                .author(userId, AuthorRole.STUDENT).content("hola").retentionClass(RetentionClass.SOCIAL)
                .moderationStatus(status).createdAt(NOW).publishedAt(NOW).build();
    }

    private ChatChannelPin pin(final UUID messageId) {
        return new ChatChannelPin(UUID.randomUUID(), channelId, messageId, userId, NOW);
    }
}

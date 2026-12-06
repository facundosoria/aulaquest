package com.utn.socialnotifications.chat.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** What a voice note upload must be, and how sending and downloading it behave. */
class ChatAudioServiceRulesTest {

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    private static final byte[] OGG = {'O', 'g', 'g', 'S', 1};

    private final ChatAudioAttachmentRepository attachments = mock(ChatAudioAttachmentRepository.class);
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final AudioStorage storage = mock(AudioStorage.class);
    private final SendMessageUseCase send = mock(SendMessageUseCase.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatChannelEventPublisher events = mock(ChatChannelEventPublisher.class);
    private final ChatAudioService service = new ChatAudioService(attachments, channels, members, storage, send,
            messages, Clock.fixed(NOW, ZoneOffset.UTC), 10L);

    private final UUID channelId = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private ChatChannel channel;

    @BeforeEach
    void setUp() {
        service.setEvents(events);
        channel = mock(ChatChannel.class);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, user)).thenReturn(true);
        when(storage.store(any(), any())).thenReturn("k.ogg");
    }

    @Test
    void anOggUploadIsKeptWithoutANegativeDuration() {
        final AudioAttachmentResponse response = service.upload(channelId, user,
                new MockMultipartFile("file", "a.ogg", "audio/ogg", OGG), -5);

        assertThat(response).isNotNull();
        verify(attachments).save(any(ChatAudioAttachment.class));
    }

    @Test
    void anUploadMustBeAnOggOrWebmOfTheRightSize() {
        assertInvalid(null);
        assertInvalid(new MockMultipartFile("file", "a.ogg", "audio/ogg", new byte[0]));
        assertInvalid(new MockMultipartFile("file", "a.ogg", "audio/ogg", new byte[11]));
        assertInvalid(new MockMultipartFile("file", "a.mp3", "audio/mpeg", OGG));
        assertInvalid(new MockMultipartFile("file", "a.ogg", null, OGG));
        assertInvalid(new MockMultipartFile("file", "a.ogg", "audio/ogg", new byte[] {'O', 'g'}));
        assertInvalid(new MockMultipartFile("file", "a.ogg", "audio/ogg", OGG) {
            @Override
            public InputStream getInputStream() throws IOException {
                throw new IOException("gone");
            }
        });
        verify(storage, never()).store(any(), any());
    }

    @Test
    void aStoredFileIsRemovedWhenItsRowCannotBeSaved() {
        when(attachments.save(any())).thenThrow(new IllegalStateException("db"));

        assertThrows(IllegalStateException.class, () -> service.upload(channelId, user,
                new MockMultipartFile("file", "a.ogg", "audio/ogg", OGG), null));
        verify(storage).delete("k.ogg");
    }

    @Test
    void onlyAWritableKnownRoomTakesAudio() {
        when(channel.isWritable()).thenReturn(false);
        assertInvalid(new MockMultipartFile("file", "a.ogg", "audio/ogg", OGG));

        final UUID unknown = UUID.randomUUID();
        when(channels.findById(unknown)).thenReturn(Optional.empty());
        assertThrows(ConversationNotFoundException.class, () -> service.send(unknown, user,
                new SendAudioMessageRequest(UUID.randomUUID(), "c", null)));
    }

    @Test
    void sendingNeedsAnUploadOfTheCallerInThatRoom() {
        assertThrows(InvalidChatRequestException.class, () -> service.send(channelId, user, null));
        assertThrows(InvalidChatRequestException.class,
                () -> service.send(channelId, user, new SendAudioMessageRequest(null, "c", null)));
        final ChatAudioAttachment others = upload(UUID.randomUUID());
        when(attachments.findById(others.getId())).thenReturn(Optional.of(others));
        assertThrows(InvalidChatRequestException.class,
                () -> service.send(channelId, user, new SendAudioMessageRequest(others.getId(), "c", null)));
    }

    @Test
    void sendingAgainAnswersTheMessageAlreadySent() {
        final UUID sent = UUID.randomUUID();
        final ChatAudioAttachment audio = upload(user);
        audio.attachTo(sent);
        when(attachments.findById(audio.getId())).thenReturn(Optional.of(audio));

        final AudioMessageResponse response = service.send(channelId, user,
                new SendAudioMessageRequest(audio.getId(), "c", 900));

        assertThat(response.messageId()).isEqualTo(sent);
        assertThat(audio.getDurationMs()).isEqualTo(900);
        verify(send, never()).send(any());
    }

    @Test
    void aShownAudioMessageIsToldToTheRoom() {
        final ChatAudioAttachment audio = upload(user);
        final ChatMessage message = message(ModerationStatus.ALLOWED, NOW);
        when(attachments.findById(audio.getId())).thenReturn(Optional.of(audio));
        when(send.send(any())).thenReturn(message);

        service.send(channelId, user, new SendAudioMessageRequest(audio.getId(), "c", null));

        verify(events).publishAfterCommit(eq(channelId), any());
    }

    @Test
    void aDownloadNeedsAKnownAttachmentAndAMessageThatStillExists() {
        final UUID unknown = UUID.randomUUID();
        when(attachments.findById(unknown)).thenReturn(Optional.empty());
        assertThrows(InvalidChatRequestException.class, () -> service.download(unknown, user));

        final ChatAudioAttachment audio = upload(user);
        audio.attachTo(UUID.randomUUID());
        when(attachments.findById(audio.getId())).thenReturn(Optional.of(audio));
        when(messages.findById(audio.getMessageId())).thenReturn(Optional.empty());
        assertThrows(InvalidChatRequestException.class, () -> service.download(audio.getId(), user));

        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, user)).thenReturn(false);
        assertThrows(ChannelAccessDeniedException.class, () -> service.download(audio.getId(), user));
    }

    @Test
    void theUploaderDownloadsTheirUnsentNote() {
        final ChatAudioAttachment audio = upload(user);
        when(attachments.findById(audio.getId())).thenReturn(Optional.of(audio));

        assertThat(service.download(audio.getId(), user).attachment()).isSameAs(audio);
        verify(storage).load("k.ogg");
    }

    private void assertInvalid(final MockMultipartFile file) {
        assertThrows(InvalidChatRequestException.class, () -> service.upload(channelId, user, file, null));
    }

    private ChatAudioAttachment upload(final UUID uploader) {
        return new ChatAudioAttachment(UUID.randomUUID(), channelId, uploader, "k.ogg", "a.ogg", "audio/ogg", 5L,
                1000, NOW);
    }

    private ChatMessage message(final ModerationStatus status, final Instant publishedAt) {
        return ChatMessage.builder().id(UUID.randomUUID()).channelId(channelId).author(user, AuthorRole.STUDENT)
                .content("audio").retentionClass(RetentionClass.SOCIAL).moderationStatus(status)
                .createdAt(NOW).publishedAt(publishedAt).build();
    }
}

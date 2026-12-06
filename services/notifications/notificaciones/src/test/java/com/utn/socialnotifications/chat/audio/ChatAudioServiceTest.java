package com.utn.socialnotifications.chat.audio;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class ChatAudioServiceTest {

    private final ChatAudioAttachmentRepository attachments = mock(ChatAudioAttachmentRepository.class);
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final AudioStorage storage = mock(AudioStorage.class);
    private final SendMessageUseCase sendMessages = mock(SendMessageUseCase.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatChannelEventPublisher events = mock(ChatChannelEventPublisher.class);
    private final ChatAudioService service = new ChatAudioService(attachments, channels, members, storage,
            sendMessages, messages, Clock.fixed(Instant.parse("2026-10-25T12:00:00Z"), ZoneOffset.UTC), 1024);

    @Test
    void uploadAcceptsARealWebmContainer() {
        final UUID channelId = UUID.randomUUID();
        final UUID uploader = UUID.randomUUID();
        writableChannel(channelId, uploader);
        when(storage.store(any(), any())).thenReturn("key.webm");
        when(attachments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.upload(channelId, uploader,
                new MockMultipartFile("file", "note.webm", "audio/webm",
                        new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1}), 1000);

        verify(storage).store(any(), any());
    }

    @Test
    void uploadRejectsBytesThatAreNotTheDeclaredContainer() {
        final UUID channelId = UUID.randomUUID();
        final UUID uploader = UUID.randomUUID();
        writableChannel(channelId, uploader);

        assertThrows(InvalidChatRequestException.class, () -> service.upload(channelId, uploader,
                new MockMultipartFile("file", "note.webm", "audio/webm", new byte[] {1, 2, 3, 4}), null));

        verify(storage, never()).store(any(), any());
    }

    @Test
    void anotherMemberCannotDownloadAnAudioMessageThatIsNotVisible() {
        final UUID channelId = UUID.randomUUID();
        final UUID uploader = UUID.randomUUID();
        final UUID reader = UUID.randomUUID();
        final UUID attachmentId = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final ChatAudioAttachment attachment = attachment(channelId, uploader, attachmentId, messageId);
        final ChatMessage message = mock(ChatMessage.class);
        when(attachment.getStorageKey()).thenReturn("key.webm");
        when(attachments.findById(attachmentId)).thenReturn(Optional.of(attachment));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reader)).thenReturn(true);
        when(messages.findById(messageId)).thenReturn(Optional.of(message));
        when(message.isVisibleTo(reader)).thenReturn(false);

        assertThrows(ChannelAccessDeniedException.class, () -> service.download(attachmentId, reader));
    }

    @Test
    void anUnsentUploadIsOnlyVisibleToItsUploader() {
        final UUID channelId = UUID.randomUUID();
        final UUID uploader = UUID.randomUUID();
        final UUID reader = UUID.randomUUID();
        final UUID attachmentId = UUID.randomUUID();
        final ChatAudioAttachment attachment = attachment(channelId, uploader, attachmentId, null);
        when(attachment.getStorageKey()).thenReturn("key.webm");
        when(attachments.findById(attachmentId)).thenReturn(Optional.of(attachment));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reader)).thenReturn(true);

        assertThrows(ChannelAccessDeniedException.class, () -> service.download(attachmentId, reader));
    }

    @Test
    void aPendingAudioMessageDoesNotPublishTheLiveEvent() {
        final UUID channelId = UUID.randomUUID();
        final UUID sender = UUID.randomUUID();
        final UUID attachmentId = UUID.randomUUID();
        final ChatAudioAttachment attachment = attachment(channelId, sender, attachmentId, null);
        final ChatMessage message = mock(ChatMessage.class);
        when(attachment.getStorageKey()).thenReturn("key.webm");
        when(attachment.getUploaderId()).thenReturn(sender);
        when(attachments.findById(attachmentId)).thenReturn(Optional.of(attachment));
        when(attachments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        writableChannel(channelId, sender);
        when(sendMessages.send(any())).thenReturn(message);
        when(message.getId()).thenReturn(UUID.randomUUID());
        when(message.isHiddenFromRoom()).thenReturn(true);
        service.setEvents(events);

        service.send(channelId, sender, new SendAudioMessageRequest(attachmentId, null, 2000));

        verify(events, never()).publishAfterCommit(any(), any());
    }

    @Test
    void downloadPropagatesAMissingStoredFileAsNotFound() {
        final UUID channelId = UUID.randomUUID();
        final UUID uploader = UUID.randomUUID();
        final UUID attachmentId = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final ChatAudioAttachment attachment = attachment(channelId, uploader, attachmentId, messageId);
        final ChatMessage message = mock(ChatMessage.class);
        when(attachment.getStorageKey()).thenReturn("missing.webm");
        when(attachments.findById(attachmentId)).thenReturn(Optional.of(attachment));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, uploader)).thenReturn(true);
        when(messages.findById(messageId)).thenReturn(Optional.of(message));
        when(message.isVisibleTo(uploader)).thenReturn(true);
        when(storage.load("missing.webm")).thenThrow(new AudioFileNotFoundException());

        assertThrows(AudioFileNotFoundException.class, () -> service.download(attachmentId, uploader));
    }
    private void writableChannel(final UUID channelId, final UUID memberId) {
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, memberId)).thenReturn(true);
    }

    private static ChatAudioAttachment attachment(final UUID channelId, final UUID uploader,
                                                  final UUID attachmentId, final UUID messageId) {
        final ChatAudioAttachment attachment = mock(ChatAudioAttachment.class);
        when(attachment.getId()).thenReturn(attachmentId);
        when(attachment.getChannelId()).thenReturn(channelId);
        when(attachment.getUploaderId()).thenReturn(uploader);
        when(attachment.getMessageId()).thenReturn(messageId);
        return attachment;
    }
}

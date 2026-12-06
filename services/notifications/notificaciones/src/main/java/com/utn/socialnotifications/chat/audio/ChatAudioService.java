package com.utn.socialnotifications.chat.audio;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Uploads, sends and serves chat audio.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatAudioService {

    /** Placeholder text stored with an audio message. */
    private static final String AUDIO_PLACEHOLDER = "Nota de voz";

    /** Request field that names the attachment. */
    private static final String ATTACHMENT_ID_FIELD = "attachment_id";

    /** WebM EBML magic bytes. */
    private static final byte[] WEBM_MAGIC = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};

    /** Ogg container magic bytes. */
    private static final byte[] OGG_MAGIC = {'O', 'g', 'g', 'S'};

    /** Attachments. */
    private final ChatAudioAttachmentRepository attachments;

    /** Channels. */
    private final ChatChannelRepository channels;

    /** Members. */
    private final ChatChannelMemberRepository members;

    /** Storage. */
    private final AudioStorage storage;

    /** Send path. */
    private final SendMessageUseCase sendMessages;

    /** Messages, to check visibility on download. */
    private final ChatMessageRepository messages;

    /** Clock. */
    private final Clock clock;

    /** Maximum accepted file size. */
    private final long maxSize;

    /** Channel event publisher, or null in tests. */
    private ChatChannelEventPublisher events;

    /**
     * Creates the service.
     *
     * @param attachmentRepository attachments.
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param audioStorage storage.
      * @param sendMessageUseCase send path.
     * @param messageRepository messages.
     * @param serviceClock clock.
     * @param maximumSize maximum file size.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatAudioService(final ChatAudioAttachmentRepository attachmentRepository,
                            final ChatChannelRepository channelRepository,
                            final ChatChannelMemberRepository memberRepository,
                            final AudioStorage audioStorage,
                            final SendMessageUseCase sendMessageUseCase,
                            final ChatMessageRepository messageRepository,
                            final Clock serviceClock,
                            @Value("${app.chat.audio.max-size-bytes:16777216}") final long maximumSize) {
        this.attachments = attachmentRepository;
        this.channels = channelRepository;
        this.members = memberRepository;
        this.storage = audioStorage;
        this.sendMessages = sendMessageUseCase;
        this.messages = messageRepository;
        this.clock = serviceClock;
        this.maxSize = maximumSize;
    }

    /**
     * Wires live delivery without breaking the existing constructor.
     *
     * @param publisher channel event publisher.
     */
    @Autowired(required = false)
    public void setEvents(final ChatChannelEventPublisher publisher) {
        this.events = publisher;
    }

    /**
     * Uploads one audio file.
     *
     * @param channelId channel.
     * @param userId uploader.
     * @param file audio file.
     * @param durationMs duration, or null.
     * @return attachment metadata.
     */
    @Transactional
    public AudioAttachmentResponse upload(final UUID channelId, final UUID userId, final MultipartFile file,
                                          final Integer durationMs) {
        requireWritableMember(channelId, userId);
        if (file == null || file.isEmpty()) {
            throw InvalidChatRequestException.required("file");
        }
        if (file.getSize() > maxSize) {
            throw new InvalidChatRequestException("file", com.utn.socialnotifications.common.web.NotificationsErrorCode
                    .VALIDATION_TOO_LONG, java.util.Map.of("max", maxSize),
                    "El archivo supera el tamaño máximo.");
        }
        final String mime = file.getContentType();
        final String normalizedMime = mime == null ? "" : mime.toLowerCase(java.util.Locale.ROOT);
        final boolean webm = normalizedMime.startsWith("audio/webm") || normalizedMime.startsWith("video/webm");
        final boolean ogg = normalizedMime.startsWith("audio/ogg") || normalizedMime.startsWith("application/ogg");
        if (!webm && !ogg || !hasExpectedMagic(file, webm)) {
            throw InvalidChatRequestException.invalid("file");
        }
        final UUID attachmentId = UUID.randomUUID();
        final String key = storage.store(attachmentId, file);
        final ChatAudioAttachment attachment = new ChatAudioAttachment(attachmentId, channelId, userId, key,
                file.getOriginalFilename(), mime, file.getSize(),
                durationMs == null || durationMs < 0 ? null : durationMs, clock.instant());
        try {
            attachments.save(attachment);
        } catch (RuntimeException ex) {
            storage.delete(key);
            throw ex;
        }
        return AudioAttachmentResponse.of(attachment);
    }

    /**
     * Sends an uploaded file as an audio message.
     *
     * @param channelId channel.
     * @param userId sender.
     * @param request attachment and idempotency key.
     * @return message and attachment metadata.
     */
    @Transactional
    public AudioMessageResponse send(final UUID channelId, final UUID userId, final SendAudioMessageRequest request) {
        requireWritableMember(channelId, userId);
        if (request == null || request.attachmentId() == null) {
            throw InvalidChatRequestException.required(ATTACHMENT_ID_FIELD);
        }
        final ChatAudioAttachment attachment = attachments.findById(request.attachmentId())
                .filter(found -> channelId.equals(found.getChannelId()))
                .filter(found -> userId.equals(found.getUploaderId()))
                .orElseThrow(() -> InvalidChatRequestException.invalid(ATTACHMENT_ID_FIELD));
        if (attachment.getMessageId() != null) {
            attachment.attachTo(attachment.getMessageId(), request.durationMs());
            attachments.save(attachment);
            return new AudioMessageResponse(attachment.getMessageId(), channelId,
                    AudioAttachmentResponse.of(attachment));
        }
        final ChatMessage message = sendMessages.send(new SendMessageCommand(channelId, userId,
                AUDIO_PLACEHOLDER, request.clientMessageId(), null, null));
        attachment.attachTo(message.getId(), request.durationMs());
        attachments.save(attachment);
        final AudioAttachmentResponse audio = AudioAttachmentResponse.of(attachment);
        if (events != null && !message.isHiddenFromRoom()) {
            events.publishAfterCommit(channelId, AudioMessageEvent.of(channelId, message.getId(), audio));
        }
        return new AudioMessageResponse(message.getId(), channelId, audio);
    }

    /**
     * Loads one attachment for a member.
     *
     * @param attachmentId attachment.
     * @param userId caller.
     * @return the file.
     */
    @Transactional(readOnly = true)
    public AudioDownload download(final UUID attachmentId, final UUID userId) {
        final ChatAudioAttachment attachment = attachments.findById(attachmentId)
                .orElseThrow(() -> InvalidChatRequestException.invalid(ATTACHMENT_ID_FIELD));
        requireMember(attachment.getChannelId(), userId);
        if (attachment.getMessageId() == null) {
            if (!userId.equals(attachment.getUploaderId())) {
                throw new ChannelAccessDeniedException();
            }
        } else {
            final ChatMessage message = messages.findById(attachment.getMessageId())
                    .orElseThrow(() -> InvalidChatRequestException.invalid(ATTACHMENT_ID_FIELD));
            if (!message.isVisibleTo(userId)) {
                throw new ChannelAccessDeniedException();
            }
        }
        return new AudioDownload(attachment, storage.load(attachment.getStorageKey()));
    }

    private static boolean hasExpectedMagic(final MultipartFile file, final boolean webm) {
        final byte[] expected = webm ? WEBM_MAGIC : OGG_MAGIC;
        try (InputStream input = file.getInputStream()) {
            final byte[] head = input.readNBytes(expected.length);
            if (head.length < expected.length) {
                return false;
            }
            for (int index = 0; index < expected.length; index++) {
                if (head[index] != expected[index]) {
                    return false;
                }
            }
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private void requireWritableMember(final UUID channelId, final UUID userId) {
        final ChatChannel channel = channels.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);
        if (!channel.isWritable()) {
            throw InvalidChatRequestException.invalid("channel_id");
        }
        requireMember(channelId, userId);
    }

    private void requireMember(final UUID channelId, final UUID userId) {
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
    }

    /**
     * Attachment plus its stored file.
     *
     * @param attachment metadata.
     * @param resource file.
     */
    public record AudioDownload(ChatAudioAttachment attachment, Resource resource) {
    }
}

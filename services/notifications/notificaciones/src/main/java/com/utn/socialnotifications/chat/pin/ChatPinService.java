package com.utn.socialnotifications.chat.pin;

import com.utn.socialnotifications.chat.audio.ChatAudioAttachmentRepository;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.MessageNotFoundException;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.poll.ChatPollRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pins of a course group channel. Any active member may pin or unpin, with a hard maximum of three.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatPinService {

    /** Maximum pinned messages per channel. */
    public static final int MAX_PINS = 3;

    /** Pins. */
    private final ChatChannelPinRepository pins;

    /** Channels. */
    private final ChatChannelRepository channels;

    /** Active memberships. */
    private final ChatChannelMemberRepository members;

    /** Messages. */
    private final ChatMessageRepository messages;

    /** Clock. */
    private final Clock clock;

    /** Polls, or null in tests. */
    private ChatPollRepository polls;

    /** Audio attachments, or null in tests. */
    private ChatAudioAttachmentRepository audio;

    /** Channel event publisher, or null in tests. */
    private ChatChannelEventPublisher events;

    /**
     * Creates the service.
     *
     * @param pinRepository pins.
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param messageRepository messages.
     * @param serviceClock clock.
     */
    public ChatPinService(final ChatChannelPinRepository pinRepository,
                          final ChatChannelRepository channelRepository,
                          final ChatChannelMemberRepository memberRepository,
                          final ChatMessageRepository messageRepository,
                          final Clock serviceClock) {
        this.pins = pinRepository;
        this.channels = channelRepository;
        this.members = memberRepository;
        this.messages = messageRepository;
        this.clock = serviceClock;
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
     * Wires poll lookup without breaking the existing constructor.
     *
     * @param pollRepository polls.
     */
    @Autowired(required = false)
    public void setPolls(final ChatPollRepository pollRepository) {
        this.polls = pollRepository;
    }

    /**
     * Wires audio lookup without breaking the existing constructor.
     *
     * @param attachmentRepository audio attachments.
     */
    @Autowired(required = false)
    public void setAudio(final ChatAudioAttachmentRepository attachmentRepository) {
        this.audio = attachmentRepository;
    }

    /**
     * Pins one message.
     *
     * @param channelId channel.
     * @param messageId message.
     * @param userId caller.
     * @return the pins after the change.
     */
    @Transactional
    public PinnedMessagesResponse pin(final UUID channelId, final UUID messageId, final UUID userId) {
        if (messageId == null) {
            throw InvalidChatRequestException.required("message_id");
        }
        requireWritableCourseGroupMember(channelId, userId);
        final ChatMessage message = messages.findById(messageId)
                .filter(found -> channelId.equals(found.getChannelId()))
                .filter(found -> found.getModerationStatus() == ModerationStatus.ALLOWED)
                .filter(found -> !found.isHiddenFromRoom())
                .orElseThrow(() -> MessageNotFoundException.of(messageId));
        if (pins.findByChannelIdAndMessageId(channelId, messageId).isPresent()) {
            return list(channelId, userId);
        }
        if (pins.countByChannelId(channelId) >= MAX_PINS) {
            throw new ChatPinLimitReachedException();
        }
        pins.save(new ChatChannelPin(UUID.randomUUID(), channelId, message.getId(), userId, clock.instant()));
        final PinnedMessagesResponse response = list(channelId, userId);
        publish(channelId, response);
        return response;
    }

    /**
     * Unpins one message.
     *
     * @param channelId channel.
     * @param messageId message.
     * @param userId caller.
     * @return the pins after the change.
     */
    @Transactional
    public PinnedMessagesResponse unpin(final UUID channelId, final UUID messageId, final UUID userId) {
        if (messageId == null) {
            throw InvalidChatRequestException.required("message_id");
        }
        requireWritableCourseGroupMember(channelId, userId);
        pins.deleteByChannelIdAndMessageId(channelId, messageId);
        final PinnedMessagesResponse response = list(channelId, userId);
        publish(channelId, response);
        return response;
    }

    /**
     * Lists the pins of a channel.
     *
     * @param channelId channel.
     * @param userId caller.
     * @return pinned messages, newest first.
     */
    @Transactional(readOnly = true)
    public PinnedMessagesResponse list(final UUID channelId, final UUID userId) {
        requireCourseGroupMember(channelId, userId);
        final List<ChatChannelPin> rows = pins.findByChannelIdOrderByPinnedAtDesc(channelId);
        if (rows.isEmpty()) {
            return new PinnedMessagesResponse(List.of());
        }
        final Map<UUID, ChatMessage> byId = messages.findAllById(
                        rows.stream().map(ChatChannelPin::getMessageId).toList())
                .stream()
                .collect(Collectors.toMap(ChatMessage::getId, Function.identity()));
        final List<PinnedMessageResponse> found = new ArrayList<>();
        for (ChatChannelPin row : rows) {
            final ChatMessage message = byId.get(row.getMessageId());
            if (message != null) {
                found.add(PinnedMessageResponse.of(message, kindOf(message.getId())));
            }
        }
        return new PinnedMessagesResponse(List.copyOf(found));
    }

    private void publish(final UUID channelId, final PinnedMessagesResponse response) {
        if (events != null) {
            events.publishAfterCommit(channelId, PinnedChangedEvent.of(channelId, response.pinnedMessages()));
        }
    }

    private void requireCourseGroupMember(final UUID channelId, final UUID userId) {
        requireCourseGroup(channelId);
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
    }

    private void requireWritableCourseGroupMember(final UUID channelId, final UUID userId) {
        final ChatChannel channel = channels.findByIdForUpdate(channelId)
                .orElseThrow(ConversationNotFoundException::new);
        if (channel.getType() != ChannelType.COURSE_GROUP) {
            throw InvalidChatRequestException.invalid("channel_id");
        }
        if (!channel.isWritable()) {
            throw InvalidChatRequestException.invalid("channel_id");
        }
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
    }

    private String kindOf(final UUID messageId) {
        if (polls != null && polls.findByMessageId(messageId).isPresent()) {
            return "POLL";
        }
        if (audio != null && audio.findByMessageId(messageId).isPresent()) {
            return "AUDIO";
        }
        return "TEXT";
    }

    private ChatChannel requireCourseGroup(final UUID channelId) {
        final ChatChannel channel = channels.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);
        if (channel.getType() != ChannelType.COURSE_GROUP) {
            throw InvalidChatRequestException.invalid("channel_id");
        }
        return channel;
    }
}

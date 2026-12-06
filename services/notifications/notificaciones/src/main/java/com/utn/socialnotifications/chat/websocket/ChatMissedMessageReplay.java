package com.utn.socialnotifications.chat.websocket;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.live.ChatLiveMessage;
import com.utn.socialnotifications.chat.message.clear.ChatRoomClearMark;
import com.utn.socialnotifications.chat.message.clear.ChatRoomClearMarkRepository;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/**
 * Hands a reconnecting client what was published while its socket was down.
 *
 * <p>A reconnection restores the subscriptions but not the messages: the broker has no memory of
 * what it broadcast, so without this a short network drop loses whatever was said during it. The
 * client says how far it got with the {@code x-last-ack-id} header on the SUBSCRIBE frame, and gets
 * everything newer, oldest first.</p>
 *
 * <p>No new storage, and no per-session buffer: the messages are in the database, read with the same
 * keyset query the history page uses. Which also means the cursor has to be a message of that
 * channel; anything else is ignored rather than answered with a history dump.</p>
 *
 * <p>Two limits worth knowing. At most 50 messages are replayed, so a client that was away for
 * longer has to load the history page instead of expecting the socket to catch it up. And the replay
 * goes to the reconnecting session alone, not to the person: their other tabs missed nothing and
 * would show the same messages twice.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatMissedMessageReplay {

    /** Header a client uses to say which message it last confirmed. */
    public static final String LAST_ACK_HEADER = "x-last-ack-id";

    /** How many messages a reconnection may catch up on. */
    private static final Limit MAX_REPLAY = Limit.of(50);

    /** Messages. */
    private final ChatMessageRepository messageRepository;

    /** Push into the broker of this replica. */
    private final ChatDelivery delivery;

    /** Personal clear marks; null when not available (HU-10 decision A). */
    private final ChatRoomClearMarkRepository clearMarkRepository;

    /** Peer blocks; null when not available (HU-13 decision A). */
    private final ChatUserBlockRepository blockRepository;

    /**
     * Creates the replay.
     *
     * @param messages message repository.
     * @param deliveries push into the broker of this replica.
     * @param clearMarks personal clear marks.
     * @param blocks peer block table.
     */
    @Autowired
    public ChatMissedMessageReplay(final ChatMessageRepository messages,
                                   final ChatDelivery deliveries,
                                   @Autowired(required = false) final ChatRoomClearMarkRepository clearMarks,
                                   @Autowired(required = false) final ChatUserBlockRepository blocks) {
        this.messageRepository = messages;
        this.delivery = deliveries;
        this.clearMarkRepository = clearMarks;
        this.blockRepository = blocks;
    }

    /**
     * Sends a session what it missed in a channel, if it asked for anything.
     *
     * @param channelId channel just subscribed to.
     * @param userId person behind the session, already checked to belong to the channel.
     * @param sessionId session to deliver to, and only that one.
     * @param lastAckId identifier the client last confirmed, null when it is not catching up.
     */
    public void replay(final UUID channelId, final UUID userId, final String sessionId,
                       final String lastAckId) {
        if (sessionId == null) {
            return;
        }
        final Optional<ChatMessage> cursor = cursor(channelId, lastAckId);
        if (cursor.isEmpty()) {
            return;
        }
        Instant after = cursor.get().getCreatedAt();
        if (clearMarkRepository != null) {
            final Instant clearedAt = clearMarkRepository.findByUserIdAndChannelId(userId, channelId)
                    .map(ChatRoomClearMark::getClearedAt).orElse(null);
            if (clearedAt != null && clearedAt.isAfter(after)) {
                after = clearedAt;
            }
        }
        final List<ChatMessage> missed = messageRepository.findMissedSince(channelId, userId, after, MAX_REPLAY);
        for (final ChatMessage message : missed) {
            if (message.isVisibleTo(userId) && !blockedBetween(userId, message.getAuthorId())) {
                sendToSession(sessionId, message);
            }
        }
    }

    /**
     * Resolves the cursor, accepting only a message of the channel being subscribed to.
     *
     * @param channelId channel just subscribed to.
     * @param lastAckId identifier the client sent.
     * @return the message to read forward from, empty when there is nothing to catch up on.
     */
    private Optional<ChatMessage> cursor(final UUID channelId, final String lastAckId) {
        if (lastAckId == null || lastAckId.isBlank()) {
            return Optional.empty();
        }
        try {
            return messageRepository.findById(UUID.fromString(lastAckId))
                    .filter(message -> channelId.equals(message.getChannelId()));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private boolean blockedBetween(final UUID a, final UUID b) {
        if (blockRepository == null || a.equals(b)) {
            return false;
        }
        return blockRepository.existsByBlockerIdAndBlockedIdAndActiveTrue(a, b)
                || blockRepository.existsByBlockerIdAndBlockedIdAndActiveTrue(b, a);
    }

    /**
     * Delivers one message to a single session.
     *
     * @param sessionId session to deliver to.
     * @param message message to replay.
     */
    private void sendToSession(final String sessionId, final ChatMessage message) {
        delivery.sendToSession(sessionId, new ChatLiveMessage(message.getId(), message.getChannelId(),
                message.getAuthorId(), message.visibleContent(), message.getCreatedAt(),
                messageRepository.findMentionedUserIds(message.getId()),
                ReplyReference.resolve(message, messageRepository::findById), message.getAuthorRole(),
                message.getAuthorType(), List.of(), message.isBroadcast()));
    }
}

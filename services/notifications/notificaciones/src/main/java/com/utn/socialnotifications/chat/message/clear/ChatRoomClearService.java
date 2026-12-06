package com.utn.socialnotifications.chat.message.clear;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatUnreadCounterService;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Upserts the personal clear mark for a user–channel pair (HU-10 T02).
 *
 * <p>A 404 is returned when the channel does not exist; a 403 when the caller is not an active member.
 * A second clear in the same conversation replaces the existing mark (BR-01).</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatRoomClearService {

    /** Channels. */
    private final ChatChannelRepository channelRepository;

    /** Channel memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Personal clear marks. */
    private final ChatRoomClearMarkRepository clearMarkRepository;

    /** Unread counters. */
    private final ChatUnreadCounterService unreadCounter;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param clearMarks clear mark repository.
     * @param unread unread counter service; clearing marks the channel read (HU-10 decision A).
     * @param serviceClock clock.
     */
    public ChatRoomClearService(final ChatChannelRepository channels,
                                final ChatChannelMemberRepository members,
                                final ChatRoomClearMarkRepository clearMarks,
                                final ChatUnreadCounterService unread,
                                final Clock serviceClock) {
        this.channelRepository = channels;
        this.memberRepository = members;
        this.clearMarkRepository = clearMarks;
        this.unreadCounter = unread;
        this.clock = serviceClock;
    }

    /**
     * Records or updates the clear mark for the caller on the given channel.
     *
     * @param channelId channel to clear.
     * @param userId caller.
     * @throws ConversationNotFoundException when the channel does not exist.
     * @throws ChannelAccessDeniedException when the caller is not an active member.
     */
    @Transactional
    public void clear(final UUID channelId, final UUID userId) {
        if (!channelRepository.existsById(channelId)) {
            throw new ConversationNotFoundException();
        }
        if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
        final var now = clock.instant();
        clearMarkRepository.findByUserIdAndChannelId(userId, channelId)
                .ifPresentOrElse(
                        mark -> mark.updateClearedAt(now),
                        () -> clearMarkRepository.save(new ChatRoomClearMark(UUID.randomUUID(), userId, channelId, now))
                );
        unreadCounter.markChannelAsRead(userId, channelId);
    }
}

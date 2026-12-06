package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.read.ReadStateUpdatedEvent;
import com.utn.socialnotifications.chat.request.MessageRequestQueries;
import com.utn.socialnotifications.chat.request.RequestCountsResponse;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Builds the chat badge from its two sources: the unread counter, cached in Redis, and the pending
 * message requests, one indexed count per folder.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatBadgeService {

    /** Unread messages. */
    private final ChatUnreadCounterService unread;

    /** Pending requests. */
    private final MessageRequestQueries requests;

    /** Channel event publisher, or null in tests. */
    private ChatChannelEventPublisher events;

    /** Clock used for read-state events. */
    private Clock clock = Clock.systemUTC();

    /**
     * Creates the service.
     *
     * @param unreadCounters unread messages.
     * @param requestQueries pending requests.
     */
    public ChatBadgeService(final ChatUnreadCounterService unreadCounters, final MessageRequestQueries requestQueries) {
        this.unread = unreadCounters;
        this.requests = requestQueries;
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
     * Wires the clock without breaking the existing constructor.
     *
     * @param serviceClock clock.
     */
    @Autowired(required = false)
    public void setClock(final Clock serviceClock) {
        if (serviceClock != null) {
            this.clock = serviceClock;
        }
    }

    /**
     * Reads the badge of one person.
     *
     * @param userId person.
     * @return their badge.
     */
    public ChatBadge badgeOf(final UUID userId) {
        final RequestCountsResponse pending = requests.counts(userId);
        return ChatBadge.of(unread.unreadOf(userId), pending.inbox(), pending.spam());
    }

    /**
     * Marks a channel read for a member and reads the badge that remains.
     *
     * @param userId reader.
     * @param channelId channel just read.
     * @return the badge, or empty when the caller is not a member and nothing was marked.
     */
    public Optional<ChatBadge> markRead(final UUID userId, final UUID channelId) {
        if (!unread.markReadForMember(userId, channelId)) {
            return Optional.empty();
        }
        if (events != null) {
            events.publishAfterCommit(channelId, ReadStateUpdatedEvent.of(channelId, userId, clock.instant()));
        }
        return Optional.of(badgeOf(userId));
    }
}

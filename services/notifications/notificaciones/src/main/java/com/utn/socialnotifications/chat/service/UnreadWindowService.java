package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatUnreadWindow;
import com.utn.socialnotifications.chat.model.ChatUnreadWindowId;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatUnreadWindowRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens, accumulates, closes and cancels unread notification windows.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class UnreadWindowService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UnreadWindowService.class);

    /** Number of rows deleted when this instance claimed one window. */
    private static final int CLAIMED_WINDOW = 1;

    /** Stored channels. */
    private final ChatChannelRepository channel_repository;

    /** Open windows. */
    private final ChatUnreadWindowRepository window_repository;

    /** In-process events for the future Kafka publisher. */
    private final ApplicationEventPublisher events;

    /** Notification decision metrics. */
    private final ChatNotificationMetrics metrics;

    /** Fixed duration from first message to close. */
    private final Duration window_duration;

    /** Time source for window expiry checks. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param channels channel repository.
     * @param windows window repository.
     * @param event_publisher event publisher.
     * @param notification_metrics notification decision metrics.
     * @param duration configured grouping duration.
     */
    @Autowired
    public UnreadWindowService(final ChatChannelRepository channels,
                                   final ChatUnreadWindowRepository windows,
                                   final ApplicationEventPublisher event_publisher,
                                   final ChatNotificationMetrics notification_metrics,
                                   @Value("${app.chat.unread_window.duration:PT15M}") final Duration duration) {
        this(channels, windows, event_publisher, notification_metrics, duration, Clock.systemUTC());
    }

    UnreadWindowService(final ChatChannelRepository channels,
                          final ChatUnreadWindowRepository windows,
                          final ApplicationEventPublisher event_publisher,
                          final ChatNotificationMetrics notification_metrics,
                          final Duration duration,
                          final Clock time_source) {
        this.channel_repository = Objects.requireNonNull(channels, "channels must not be null");
        this.window_repository = Objects.requireNonNull(windows, "windows must not be null");
        this.events = Objects.requireNonNull(event_publisher, "event_publisher must not be null");
        this.metrics = Objects.requireNonNull(notification_metrics, "notification_metrics must not be null");
        this.window_duration = Objects.requireNonNull(duration, "duration must not be null");
        this.clock = Objects.requireNonNull(time_source, "time_source must not be null");
    }

    /**
     * Adds one message to the recipient's fixed grouping window.
     *
     * @param recipient_id notification recipient.
     * @param message message that passed notification gates.
     */
    @Transactional
    public void record(final UUID recipient_id, final ChatMessage message) {
        Objects.requireNonNull(recipient_id, "recipient_id must not be null");
        Objects.requireNonNull(message, "message must not be null");
        channel_repository.findByIdForUpdate(message.getChannelId()).ifPresentOrElse(
                channel -> record(recipient_id, message, channel),
                () -> LOGGER.warn("Skipping unread window for message {} because channel {} is missing",
                        message.getId(), message.getChannelId()));
    }

    /**
     * Cancels the recipient's open window for a channel.
     *
     * @param recipient_id notification recipient.
     * @param channel_id channel identifier.
     */
    @Transactional
    public void cancel(final UUID recipient_id, final UUID channel_id) {
        final Optional<ChatUnreadWindow> window = window_repository.findById(
                new ChatUnreadWindowId(recipient_id, channel_id));
        if (window_repository.delete_by_recipient_id_and_channel_id(recipient_id, channel_id) == CLAIMED_WINDOW) {
            window.ifPresent(closed -> metrics.recordWindowCancelled(closed.get_room_kind()));
        }
    }

    /**
     * Closes every expired window and emits one in-process event per claimed row.
     *
     * @return number of windows closed.
     */
    @Transactional
    public int expire_overdue() {
        final Instant now = clock.instant();
        final List<ChatUnreadWindow> expired = window_repository.find_expired(now);
        int closed = 0;
        for (ChatUnreadWindow window : expired) {
            if (window_repository.claim_expired(window.get_recipient_id(), window.get_channel_id(), now) == CLAIMED_WINDOW) {
                publish(window);
                metrics.recordGroupingSaved(window.get_room_kind(), window.get_unread_count());
                closed++;
            }
        }
        return closed;
    }

    private void record(final UUID recipient_id, final ChatMessage message, final ChatChannel channel) {
        final Instant started_at = message.getCreatedAt();
        if (window_repository.increment(recipient_id, message.getChannelId(), message.getAuthorId()) == 0) {
            insert_window(recipient_id, message, channel, started_at);
        }
    }

    private void insert_window(final UUID recipient_id,
                               final ChatMessage message,
                               final ChatChannel channel,
                               final Instant started_at) {
        // ponytail: per-channel DB lock avoids duplicate opener races without database-specific upsert SQL.
        window_repository.save(new ChatUnreadWindow(
                recipient_id,
                message.getChannelId(),
                message.getAuthorId(),
                channel.getRoomKind(),
                started_at,
                started_at.plus(window_duration)));
    }

    private void publish(final ChatUnreadWindow window) {
        events.publishEvent(new ChatUnreadWindowExpired(
                window.get_recipient_id(),
                window.get_channel_id(),
                window.get_room_kind(),
                window.get_sender_id(),
                window.get_unread_count(),
                window.get_window_started_at()));
    }
}

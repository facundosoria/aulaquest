package com.utn.socialnotifications.chat.metrics;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Low-cardinality metrics for chat notification decisions.
 */
@Component
public final class ChatNotificationMetrics {

    /** Published notification events. */
    public static final String EVENTS_PUBLISHED = "chat_notification_events_published";

    /** Events suppressed because the recipient is already present. */
    public static final String SUPPRESSED_PRESENCE = "chat_notification_events_suppressed_presence";

    /** Events suppressed because the recipient silenced the channel. */
    public static final String SUPPRESSED_MUTE = "chat_notification_events_suppressed_mute";

    /** Events suppressed by moderation. */
    public static final String SUPPRESSED_MODERATION = "chat_notification_events_suppressed_moderation";

    /** Events saved by unread grouping windows. */
    public static final String GROUPING_EVENTS_SAVED = "chat_notification_grouping_events_saved";

    /** Unread windows cancelled by early reads. */
    public static final String UNREAD_WINDOWS_CANCELLED = "chat_notification_unread_windows_cancelled";

    /** Channel type tag. */
    public static final String TAG_CHANNEL_TYPE = "channel_type";

    /** Moderation decision tag. */
    public static final String TAG_DECISION = "decision";

    /** Pending moderation held the notification. */
    public static final String DECISION_PENDING_RETAINED = "pending_retained";

    /** Blocked moderation discarded the notification. */
    public static final String DECISION_BLOCKED_DISCARDED = "blocked_discarded";

    /** Bounded fallback for impossible missing-channel cases. */
    static final String UNKNOWN_CHANNEL_TYPE = "unknown";

    /** Metrics registry. */
    private final MeterRegistry registry;

    /**
     * Creates the metrics facade.
     *
     * @param meterRegistry metrics registry.
     */
    public ChatNotificationMetrics(final MeterRegistry meterRegistry) {
        this.registry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    }

    /**
     * Records a published chat notification event.
     *
     * @param channelType bounded channel type.
     */
    public void recordPublished(final ChannelType channelType) {
        increment(EVENTS_PUBLISHED, channelType, 1.0D);
    }

    /**
     * Records one event suppressed because the recipient was already present.
     *
     * @param channelType bounded channel type.
     */
    public void recordSuppressedByPresence(final ChannelType channelType) {
        increment(SUPPRESSED_PRESENCE, channelType, 1.0D);
    }

    /**
     * Records one event suppressed because the recipient silenced the channel.
     *
     * @param channelType bounded channel type.
     */
    public void recordSuppressedByMute(final ChannelType channelType) {
        increment(SUPPRESSED_MUTE, channelType, 1.0D);
    }

    /**
     * Records one notification suppressed by moderation.
     *
     * @param channelType bounded channel type.
     * @param status moderation status.
     */
    public void recordSuppressedByModeration(final ChannelType channelType, final ModerationStatus status) {
        final String decision = switch (status) {
            case PENDING -> DECISION_PENDING_RETAINED;
            case BLOCKED -> DECISION_BLOCKED_DISCARDED;
            default -> null;
        };
        if (decision != null) {
            registry.counter(SUPPRESSED_MODERATION,
                    TAG_CHANNEL_TYPE, tag(channelType),
                    TAG_DECISION, decision).increment();
        }
    }

    /**
     * Records how many notification events a closed unread window saved.
     *
     * @param roomKind room kind carried by the window.
     * @param unreadCount messages accumulated in the window.
     */
    public void recordGroupingSaved(final RoomKind roomKind, final int unreadCount) {
        final int saved = Math.max(0, unreadCount - 1);
        if (saved > 0) {
            increment(GROUPING_EVENTS_SAVED, ChannelType.from(roomKind), saved);
        }
    }

    /**
     * Records a window cancelled because the recipient read before expiry.
     *
     * @param roomKind room kind carried by the window.
     */
    public void recordWindowCancelled(final RoomKind roomKind) {
        increment(UNREAD_WINDOWS_CANCELLED, ChannelType.from(roomKind), 1.0D);
    }

    private void increment(final String name, final ChannelType channelType, final double amount) {
        registry.counter(name, TAG_CHANNEL_TYPE, tag(channelType)).increment(amount);
    }

    static String tag(final ChannelType channelType) {
        if (channelType == null) {
            return UNKNOWN_CHANNEL_TYPE;
        }
        return channelType.name().toLowerCase(Locale.ROOT);
    }
}

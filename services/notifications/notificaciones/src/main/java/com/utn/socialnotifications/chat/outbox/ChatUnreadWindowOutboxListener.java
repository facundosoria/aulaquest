package com.utn.socialnotifications.chat.outbox;

import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.dto.UnreadWindowEventEnvelope;
import com.utn.socialnotifications.chat.dto.UnreadWindowEventPayload;
import com.utn.socialnotifications.chat.service.ChatUnreadWindowExpired;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Converts closed unread windows into durable bus events. */
@Component
public final class ChatUnreadWindowOutboxListener {

    /** Event type consumed by notifications. */
    public static final String EVENT_TYPE = "CHAT_UNREAD_MESSAGES";

    /** Producer name used in the envelope. */
    private static final String PRODUCER = "tema-11-chat";

    /** Aggregate type stored in the outbox. */
    private static final String AGGREGATE_TYPE = "chat_unread_window";

    /** Outbox writer. */
    private final ChatOutboxWriter outboxWriter;

    /** Notification publication metrics. */
    private final ChatNotificationMetrics metrics;

    /**
     * Creates the listener.
     *
     * @param writer outbox writer.
     * @param notificationMetrics notification publication metrics.
     */
    public ChatUnreadWindowOutboxListener(final ChatOutboxWriter writer,
                                          final ChatNotificationMetrics notificationMetrics) {
        this.outboxWriter = Objects.requireNonNull(writer, "writer must not be null");
        this.metrics = Objects.requireNonNull(notificationMetrics, "notificationMetrics must not be null");
    }

    /**
     * Enqueues one bus event for an expired window.
     *
     * @param event expired window event.
     */
    @EventListener
    public void onWindowExpired(final ChatUnreadWindowExpired event) {
        final UnreadWindowEventPayload payload = new UnreadWindowEventPayload(
                event.recipient_id(),
                event.channel_id(),
                event.channel_type(),
                event.sender_id(),
                event.unread_count(),
                event.window_started_at()
        );
        final UnreadWindowEventEnvelope<UnreadWindowEventPayload> envelope =
                UnreadWindowEventEnvelope.create(EVENT_TYPE, PRODUCER, payload);
        outboxWriter.enqueue(envelope.eventId(), EVENT_TYPE, AGGREGATE_TYPE, event.recipient_id(), envelope);
        metrics.recordPublished(ChannelType.from(event.channel_type()));
    }
}

package com.utn.socialnotifications.chat.retention.event;

import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Event producer for the chat retention lifecycle events (HU 5/2 - T03, T05, BR-01, BR-02).
 *
 * <p>Wraps each payload in the canonical {@link EventEnvelope} and stores it in the chat outbox, keyed by
 * channel ID, so the relay publishes it to {@code chat.events}. The row is written in the caller's
 * transaction: the retention state change and its event commit together, and an event is never lost
 * because the broker was unreachable at that moment.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ChatRetentionEventProducer {

    /** Default target topic for chat events. */
    public static final String DEFAULT_TOPIC = "chat.events";

    /** Event type name for retention started. */
    public static final String EVENT_TYPE = "CHAT_RETENTION_STARTED";

    /** Event type name for retention expiring (pre-warning, HU 5/2 - T05). */
    public static final String EVENT_TYPE_EXPIRING = "CHAT_RETENTION_EXPIRING";

    /** Event type name for retention expired (HU 5/2 - T05). */
    public static final String EVENT_TYPE_EXPIRED = "CHAT_RETENTION_EXPIRED";

    /** Event type name for retention extended (HU 5/2 - T07). */
    public static final String EVENT_TYPE_EXTENDED = "CHAT_RETENTION_EXTENDED";

    /** Event type name for retention anonymization requested (HU 5/2 - T07). */
    public static final String EVENT_TYPE_ANONYMIZATION_REQUESTED = "CHAT_RETENTION_ANONYMIZATION_REQUESTED";

    /** Producer identifier in canonical envelope. */
    public static final String PRODUCER = "tema-11-chat";

    /** Aggregate type of the retention outbox rows. */
    private static final String AGGREGATE_TYPE = "chat_channel_retention";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatRetentionEventProducer.class);

    /** Chat outbox the events are stored in. */
    private final ChatOutboxWriter outboxWriter;

    /**
     * Constructs the event producer with Spring DI.
     *
     * @param writer chat outbox writer.
     */
    public ChatRetentionEventProducer(final ChatOutboxWriter writer) {
        this.outboxWriter = Objects.requireNonNull(writer, "writer must not be null");
    }

    /**
     * Stores a retention started event in the outbox (HU 5/2 - T03, BR-02).
     *
     * @param payload retention started payload; ignored when null.
     */
    public void publishRetentionStarted(final ChatRetentionStartedPayload payload) {
        if (payload == null) {
            LOGGER.warn("ChatRetentionStartedPayload is null, skipping outbox enqueue");
            return;
        }
        enqueue(EVENT_TYPE, payload.channelId(), payload);
    }

    /**
     * Stores a retention expiring pre-warning event in the outbox (HU 5/2 - T05, BR-02).
     *
     * @param payload retention expiring payload; ignored when null.
     */
    public void publishRetentionExpiring(final ChatRetentionExpiringPayload payload) {
        if (payload == null) {
            LOGGER.warn("ChatRetentionExpiringPayload is null, skipping outbox enqueue");
            return;
        }
        enqueue(EVENT_TYPE_EXPIRING, payload.channelId(), payload);
    }

    /**
     * Stores a retention expired event in the outbox (HU 5/2 - T05, BR-01).
     *
     * @param payload retention expired payload; ignored when null.
     */
    public void publishRetentionExpired(final ChatRetentionExpiredPayload payload) {
        if (payload == null) {
            LOGGER.warn("ChatRetentionExpiredPayload is null, skipping outbox enqueue");
            return;
        }
        enqueue(EVENT_TYPE_EXPIRED, payload.channelId(), payload);
    }

    private <T> void enqueue(final String eventType, final UUID channelId, final T payload) {
        final EventEnvelope<T> envelope = EventEnvelope.create(eventType, PRODUCER, payload);
        outboxWriter.enqueue(envelope.eventId(), eventType, AGGREGATE_TYPE, channelId, envelope);
        LOGGER.debug("Queued {} for channel {} in the chat outbox", eventType, channelId);
    }
}

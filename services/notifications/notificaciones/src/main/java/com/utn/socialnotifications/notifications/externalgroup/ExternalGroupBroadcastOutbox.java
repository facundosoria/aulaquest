package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.chat.dto.ExternalGroupBroadcastRequested;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Clock;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores a course-group broadcast in the outbox. The relay owns the send.
 */
@Component
public class ExternalGroupBroadcastOutbox {

    /** Aggregate the broadcast is about. */
    static final String AGGREGATE_TYPE = "CHAT_CHANNEL";

    /** Transactional outbox. */
    private final OutboxEventRepository outbox;

    /** Clock for the row timestamp. */
    private final Clock clock;

    /** Topic shared with the bell events. */
    private final String topic;

    /**
     * Creates the recorder.
     *
     * @param outboxEvents transactional outbox.
     * @param timeClock clock.
     * @param chatEventsTopic chat events topic.
     */
    public ExternalGroupBroadcastOutbox(final OutboxEventRepository outboxEvents,
                                        final Clock timeClock,
                                        @Value("${app.kafka.topics.chat-events:chat.events}")
                                        final String chatEventsTopic) {
        this.outbox = Objects.requireNonNull(outboxEvents, "outboxEvents must not be null");
        this.clock = Objects.requireNonNull(timeClock, "timeClock must not be null");
        this.topic = Objects.requireNonNull(chatEventsTopic, "chatEventsTopic must not be null");
    }

    /**
     * Records one broadcast in the caller's transaction, or its own when the
     * chat send has already committed.
     *
     * @param requested envelope produced by chat.
     */
    @EventListener
    @Transactional
    public void record(final ExternalGroupBroadcastRequested requested) {
        OutboxEvent event = new OutboxEvent(requested.eventId(), ExternalGroupBroadcastListener.EVENT_TYPE,
                AGGREGATE_TYPE, requested.courseId(), topic, requested.envelopeJson(), clock.instant());
        event.assignMessageKey(requested.courseId().toString());
        outbox.save(event);
    }
}

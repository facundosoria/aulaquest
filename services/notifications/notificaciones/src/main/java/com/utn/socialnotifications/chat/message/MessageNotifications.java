package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.service.ChatMessageEventPublisher;
import java.util.List;
import org.springframework.stereotype.Component;

/** Groups notification dependencies for the send use case. */
@Component
public final class MessageNotifications {

    /** Hand-offs after storing. */
    private final List<MessageFanout> messageFanouts;

    /** Durable bus publication. */
    private final ChatMessageEventPublisher publisher;

    /** Notification decision metrics. */
    private final ChatNotificationMetrics notificationMetrics;

    /** The people a group message mentions, who are told about it (HU3/16). */
    private final MentionStage mentionStage;

    /**
     * Creates the notification dependencies.
     *
     * @param fanoutList hand-offs after storing.
     * @param busPublisher durable bus publisher.
     * @param metricsRecorder notification decision metrics.
     * @param mentionResolver the people a group message mentions.
     */
    public MessageNotifications(final List<MessageFanout> fanoutList,
                                final ChatMessageEventPublisher busPublisher,
                                final ChatNotificationMetrics metricsRecorder,
                                final MentionStage mentionResolver) {
        this.messageFanouts = List.copyOf(fanoutList);
        this.publisher = busPublisher;
        this.notificationMetrics = metricsRecorder;
        this.mentionStage = mentionResolver;
    }

    /**
     * @return hand-offs after storing.
     */
    public List<MessageFanout> fanouts() {
        return messageFanouts;
    }

    /**
     * @return durable bus publisher.
     */
    public ChatMessageEventPublisher eventPublisher() {
        return publisher;
    }

    /**
     * @return notification decision metrics.
     */
    public ChatNotificationMetrics metrics() {
        return notificationMetrics;
    }

    /**
     * @return the people a group message mentions.
     */
    public MentionStage mentions() {
        return mentionStage;
    }
}

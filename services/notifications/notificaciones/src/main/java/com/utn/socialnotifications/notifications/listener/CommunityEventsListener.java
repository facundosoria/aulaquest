package com.utn.socialnotifications.notifications.listener;

import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer for the community domain (G08, {@code community.events}).
 *
 * <p>Community questions and answers become in-app notifications for the
 * user in {@code payload.recipient_user_id}, student or docente. They take the
 * catalog-backed path: trigger, approved template and recipient policy.
 * Any other event type is discarded as {@code unsupported_type}.</p>
 */
@Component
@Profile("kafka")
public final class CommunityEventsListener {

    /** Dedicated consumer group ID for community events. */
    public static final String GROUP_ID = "tpi-notifications-community-events";

    /** Community event types that become in-app notifications. */
    static final Set<String> COMMUNITY_ALLOWED_TYPES = Set.of(
            "COMMUNITY_ANSWER_RECEIVED",
            "COMMUNITY_COMMENT_RECEIVED",
            "COMMUNITY_ANSWER_ACCEPTED",
            "COMMUNITY_CONTENT_MODERATED",
            "COMMUNITY_AGENT_REPLY_READY",
            "COMMUNITY_REPORTS_PENDING_REMINDER",
            "COMMUNITY_TEACHER_VALIDATION_CHANGED",
            "COMMUNITY_REPORT_REVIEWED",
            "COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED",
            "COMMUNITY_CONTENT_EDITED",
            "COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED",
            "COMMUNITY_REPORT_CREATED"
    );

    /** Notification use cases for catalog-backed events. */
    private final NotificationService notificationService;

    /**
     * Creates the listener.
     *
     * @param service notification service.
     */
    public CommunityEventsListener(final NotificationService service) {
        this.notificationService = service;
    }

    /**
     * Consumes community events from a raw JSON payload.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ACK.
     */
    @KafkaListener(
            topics = "${app.kafka.topics.community-events}",
            groupId = "${app.kafka.consumer.community.events-group:tpi-notifications-community-events}")
    public void onCommunityEvent(final String payload, final Acknowledgment acknowledgment) {
        notificationService.processEvent(payload, acknowledgment, COMMUNITY_ALLOWED_TYPES);
    }

    /**
     * Consumes an already deserialized community event.
     *
     * @param event deserialized envelope.
     * @param acknowledgment Kafka manual ACK.
     */
    public void onCommunityEvent(final EventEnvelope<?> event, final Acknowledgment acknowledgment) {
        notificationService.processEvent(event, acknowledgment, COMMUNITY_ALLOWED_TYPES);
    }
}

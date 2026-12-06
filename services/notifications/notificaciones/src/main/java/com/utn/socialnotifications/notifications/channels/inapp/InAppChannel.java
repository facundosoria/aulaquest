package com.utn.socialnotifications.notifications.channels.inapp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * In-app bell/badge channel. Delivers persisted notifications
 * to user bell storage and live SSE streams.
 */
@Component
public final class InAppChannel {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(InAppChannel.class);

    /** User bell history repository. */
    private final UserNotificationRepository userNotificationRepository;

    /** Live stream dispatcher and unread counter service. */
    private final UserNotificationService userNotificationService;

    /** JSON mapper to extract metadata attributes like targetUrl. */
    private final ObjectMapper objectMapper;

    /** User notification preferences service. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Default constructor for test harnesses where bell
     * persistence is mocked or omitted.
     */
    public InAppChannel() {
        this(null, null, new ObjectMapper(), null);
    }

    /**
     * Creates the in-app delivery channel with live bell storage,
     * stream dependencies and user preferences.
     *
     * @param userNotifications user notification repository.
     * @param userNotificationsService live stream service.
     * @param mapper JSON mapper.
     * @param prefService user notification preference service.
     */
    @Autowired
    public InAppChannel(final UserNotificationRepository userNotifications,
                        final UserNotificationService userNotificationsService,
                        final ObjectMapper mapper,
                        @Autowired(required = false) final NotificationPreferenceService prefService) {
        this.userNotificationRepository = userNotifications;
        this.userNotificationService = userNotificationsService;
        this.objectMapper = mapper != null ? mapper : new ObjectMapper();
        this.preferenceService = prefService;
    }

    /**
     * Backward-compatible constructor for tests.
     *
     * @param userNotifications user notification repository.
     * @param userNotificationsService live stream service.
     * @param mapper JSON mapper.
     */
    public InAppChannel(final UserNotificationRepository userNotifications,
                        final UserNotificationService userNotificationsService,
                        final ObjectMapper mapper) {
        this(userNotifications, userNotificationsService, mapper, null);
    }

    /**
     * Delivers a notification to the in-app bell, records it in
     * user bell history, and publishes live stream event.
     *
     * @param notification persisted notification.
     */
    public void send(final Notification notification) {
        LOGGER.info("In-app notification id={} eventType={}",
                notification.getId(), notification.getEventType());
        if (userNotificationRepository == null || userNotificationService == null) {
            return;
        }

        if (preferenceService != null
                && !preferenceService.isCategoryEnabled(notification.getRecipientId(), notification.getEventType())) {
            LOGGER.info("In-app notification skipped for recipient={} due to disabled category preference: {}",
                    notification.getRecipientId(), notification.getEventType());
            return;
        }

        String targetUrl = normalizeTargetUrl(notification);
        UUID userNotificationId = notification.getId() != null ? notification.getId() : UUID.randomUUID();
        Instant createdAt = notification.getCreatedAt() != null ? notification.getCreatedAt() : Instant.now();
        String title = TextLimiter.truncate(notification.getTitle(), UserNotification.TITLE_LENGTH);
        String body = TextLimiter.truncate(notification.getBody(), UserNotification.BODY_LENGTH);

        UserNotification userNotification = UserNotification.forEventScoped(
                userNotificationId,
                new NotificationOwner(notification.getRecipientId(), notification.getOrganizationId()),
                title,
                body,
                targetUrl,
                createdAt,
                notification.getEventType()
        );
        userNotification.withLocalization(notification.getMetadata(), UserNotification.TEXT_SOURCE_SYSTEM);
        if (notification.isRead()) {
            userNotification.markAsRead();
        }

        userNotificationRepository.save(userNotification);
        userNotificationService.publishReceived(userNotification);
    }

    /**
     * Keeps a safe deep link and drops any other value.
     *
     * @param notification source row; metadata may carry a target URL.
     * @return a relative path or http(s) URL, or null when unsafe.
     */
    private String normalizeTargetUrl(final Notification notification) {
        String raw = extractTargetUrl(notification.getMetadata(), notification.getEventType());
        String normalized = TargetUrlNormalizer.normalize(raw);
        if (raw != null && !raw.isBlank() && normalized == null) {
            LOGGER.warn("Dropping unsafe target URL on in-app notification id={}", notification.getId());
        }
        return normalized;
    }

    /**
     * Reads the link from the metadata: {@code target_url}, {@code link},
     * the attempt review of a completed challenge or the retest review of a practical challenge.
     *
     * @param metadata JSON string of metadata, the event payload.
     * @param eventType source event type.
     * @return extracted url or null.
     */
    private String extractTargetUrl(final String metadata, final String eventType) {
        if (metadata == null || metadata.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(metadata);
            if (root.hasNonNull("target_url")) {
                return root.path("target_url").asText();
            }
            if (root.hasNonNull("link")) {
                return root.path("link").asText();
            }
            if (ChallengeResultLink.EVENT_TYPE.equals(eventType)) {
                return ChallengeResultLink.of(root);
            }
            if (PracticalRetestLink.EVENT_TYPE.equals(eventType)) {
                return PracticalRetestLink.of(root);
            }
        } catch (Exception ex) {
            LOGGER.debug("Could not extract target_url from notification metadata: {}", ex.getMessage());
        }
        return null;
    }
}

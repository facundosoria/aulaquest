package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persists marketplace notifications in one batch and publishes per-user bell updates. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class MarketFanOutService {

    /** Per-user notification persistence. */
    private final UserNotificationRepository userNotificationRepository;

    /** Bumps unread badges and emits realtime bell events. */
    private final UserNotificationService userNotificationService;

    /** User notification preferences service. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Creates the marketplace fan-out service with preferences support.
     *
     * @param userNotifications per-user notification repository.
     * @param notificationService realtime notification publisher.
     * @param prefService user notification preference service.
     */
    @Autowired
    public MarketFanOutService(final UserNotificationRepository userNotifications,
                               final UserNotificationService notificationService,
                               @Autowired(required = false) final NotificationPreferenceService prefService) {
        this.userNotificationRepository = userNotifications;
        this.userNotificationService = notificationService;
        this.preferenceService = prefService;
    }

    /**
     * Creates the marketplace fan-out service without preference filtering.
     *
     * @param userNotifications per-user notification repository.
     * @param notificationService realtime notification publisher.
     */
    public MarketFanOutService(final UserNotificationRepository userNotifications,
                               final UserNotificationService notificationService) {
        this(userNotifications, notificationService, null);
    }

    /**
     * Persists one market notification per recipient who has this category enabled,
     * and emits live bell updates.
     *
     * @param recipients active enrolled student user ids.
     * @param request fan-out data copied from the market event.
     */
    @Transactional
    public void fanOut(final List<UUID> recipients, final MarketFanOutRequest request) {
        if (recipients.isEmpty()) {
            return;
        }

        List<UUID> activeRecipients = preferenceService == null
                ? recipients
                : recipients.stream()
                        .filter(recipient -> preferenceService.isCategoryEnabled(recipient, request.notificationType()))
                        .toList();

        if (activeRecipients.isEmpty()) {
            return;
        }

        UserNotification.MarketContext context = new UserNotification.MarketContext(
                request.notificationType(), request.tradeItemId(), request.auctionEndsAt());
        UUID organizationId = EventOrganization.require(request.organizationId());
        List<UserNotification> notifications = activeRecipients.stream()
                .map(recipient -> UserNotification.forMarketNotificationScoped(
                        UUID.randomUUID(), new NotificationOwner(recipient, organizationId),
                        request.title(), request.body(), request.targetUrl(),
                        request.createdAt(), context))
                .toList();
        userNotificationRepository.saveAll(notifications);
        notifications.forEach(userNotificationService::publishReceived);
    }

    /**
     * Data needed to fan one market event out to many recipients.
     *
     * @param title notification title.
     * @param body notification body.
     * @param targetUrl marketplace deep link.
     * @param notificationType persisted notification type.
     * @param tradeItemId marketplace trade item identifier.
     * @param auctionEndsAt auction end timestamp, or {@code null} for trade rows.
     * @param createdAt creation timestamp.
     * @param organizationId organization owning the market event, required.
     */
    public record MarketFanOutRequest(String title, String body, String targetUrl, String notificationType,
                                      String tradeItemId, Instant auctionEndsAt, Instant createdAt,
                                      UUID organizationId) {
    }
}

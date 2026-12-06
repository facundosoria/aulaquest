package com.utn.socialnotifications.notifications.terms;

import com.utn.socialnotifications.notifications.cache.UnreadCountCacheService;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists terms notices one page at a time, each page in its own transaction.
 *
 * <p>A page skips the users who already got the notice from the same event, so retrying an event after
 * a partial failure does not duplicate rows, while a later event for the same version still notifies.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TermsFanOutWriter {

    /** Per-user notification persistence. */
    private final UserNotificationRepository userNotificationRepository;

    /** Bumps unread badges and emits realtime bell events. */
    private final UserNotificationService userNotificationService;

    /** Cached unread counters. */
    private final UnreadCountCacheService unreadCountCacheService;

    /** Category preferences; terms notices follow Sistema. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Creates the writer.
     *
     * @param userNotifications per-user notification repository.
     * @param notificationService realtime notification publisher.
     * @param unreadCounters cached unread counters.
     */
    public TermsFanOutWriter(final UserNotificationRepository userNotifications,
                             final UserNotificationService notificationService,
                             final UnreadCountCacheService unreadCounters) {
        this(userNotifications, notificationService, unreadCounters, null);
    }

    /**
     * Creates the writer with preference checks.
     *
     * @param userNotifications per-user notification repository.
     * @param notificationService realtime notification publisher.
     * @param unreadCounters cached unread counters.
     * @param preferences in-app category preferences, optional.
     */
    @Autowired
    public TermsFanOutWriter(final UserNotificationRepository userNotifications,
                             final UserNotificationService notificationService,
                             final UnreadCountCacheService unreadCounters,
                             @Autowired(required = false) final NotificationPreferenceService preferences) {
        this.userNotificationRepository = userNotifications;
        this.userNotificationService = notificationService;
        this.unreadCountCacheService = unreadCounters;
        this.preferenceService = preferences;
    }

    /**
     * Persists the notice for the users of one page that do not have it yet.
     *
     * @param userIds recipients in this page.
     * @param organizationId organization owning these recipients.
     * @param notice rendered notice.
     * @return number of rows written.
     */
    @Transactional
    public int writePage(final List<UUID> userIds, final UUID organizationId, final TermsNotice notice) {
        if (userIds.isEmpty()) {
            return 0;
        }
        Set<UUID> alreadyNotified = new HashSet<>(
                userNotificationRepository.findUserIdsNotifiedBy(notice.eventId(), userIds, organizationId));
        Instant createdAt = Instant.now();
        UserNotification.ReferencedContent content =
                new UserNotification.ReferencedContent(notice.title(), notice.body(), notice.targetUrl());
        UserNotification.ReferenceSource source = new UserNotification.ReferenceSource(
                notice.notificationType(), notice.versionCode(), notice.eventId());
        List<UserNotification> rows = userIds.stream()
                .distinct()
                .filter(userId -> !alreadyNotified.contains(userId))
                .filter(userId -> allows(userId, notice.notificationType()))
                .map(userId -> UserNotification.forReference(UUID.randomUUID(),
                        new NotificationOwner(userId, organizationId), content, createdAt, source))
                .toList();
        userNotificationRepository.saveAll(rows);
        rows.forEach(userNotificationService::publishReceived);
        return rows.size();
    }

    /**
     * Archives the active notices of one type for a version and resets the affected unread counters.
     *
     * @param notificationType notice type to archive.
     * @param versionCode terms version code.
     * @param organizationId organization owning the notices.
     * @return number of archived rows.
     */
    @Transactional
    public int archive(final String notificationType, final String versionCode, final UUID organizationId) {
        List<UUID> users = userNotificationRepository.findUsersWithActiveReference(
                notificationType, versionCode, organizationId);
        int archived = userNotificationRepository.archiveByReference(notificationType, versionCode, organizationId);
        users.forEach(userId -> unreadCountCacheService.reset(organizationId, userId));
        return archived;
    }

    private boolean allows(final UUID userId, final String notificationType) {
        return preferenceService == null || preferenceService.isCategoryEnabled(userId, notificationType);
    }

    /**
     * Rendered terms notice shared by every recipient of an event.
     *
     * @param eventId id of the event that produced it.
     * @param notificationType persisted notification type, the event type.
     * @param versionCode terms version code.
     * @param title rendered title.
     * @param body rendered body.
     * @param targetUrl deep link.
     */
    public record TermsNotice(UUID eventId, String notificationType, String versionCode, String title,
                              String body, String targetUrl) {
    }
}

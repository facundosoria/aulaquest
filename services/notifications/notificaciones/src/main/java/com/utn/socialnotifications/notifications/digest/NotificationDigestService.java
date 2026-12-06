package com.utn.socialnotifications.notifications.digest;

import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consolidates notifications into smart digest groups to reduce cognitive load and bell spam.
 */
@Service
public class NotificationDigestService {

    /** Default aggregation window when none is provided. */
    public static final Duration DEFAULT_WINDOW = Duration.ofMinutes(30);

    /** Notification storage repository. */
    private final NotificationRepository notificationRepository;

    /**
     * Creates the digest service.
     *
     * @param repository notification repository.
     */
    public NotificationDigestService(final NotificationRepository repository) {
        this.notificationRepository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Calculates the aggregated notification digest for a recipient within a sliding time window.
     *
     * @param recipientId recipient user identifier.
     * @param window maximum elapsed duration between notifications of the same type to be grouped.
     * @return consolidated digest response.
     */
    @Transactional(readOnly = true)
    public NotificationDigestResponse getDigest(final UUID recipientId, final Duration window) {
        Objects.requireNonNull(recipientId, "recipientId");
        Duration effectiveWindow = (window == null || window.isNegative() || window.isZero()) ? DEFAULT_WINDOW : window;

        List<Notification> raw = notificationRepository.findByRecipientIdOrderByCreatedAtDesc(recipientId);
        if (raw == null || raw.isEmpty()) {
            return new NotificationDigestResponse(Collections.emptyList(), 0, 0);
        }

        List<NotificationDigestItem> digestItems = aggregate(raw, effectiveWindow);
        return new NotificationDigestResponse(digestItems, raw.size(), digestItems.size());
    }

    /**
     * Aggregates a list of notifications ordered by createdAt descending.
     *
     * @param notifications list of notifications ordered descending.
     * @param window time window.
     * @return list of digest items.
     */
    public List<NotificationDigestItem> aggregate(final List<Notification> notifications, final Duration window) {
        if (notifications == null || notifications.isEmpty()) {
            return Collections.emptyList();
        }

        List<NotificationDigestItem> results = new ArrayList<>();
        List<Notification> currentGroup = new ArrayList<>();

        for (Notification notification : notifications) {
            if (currentGroup.isEmpty()) {
                currentGroup.add(notification);
                continue;
            }

            Notification head = currentGroup.get(0);
            boolean sameType = Objects.equals(head.getEventType(), notification.getEventType());
            boolean withinWindow = Duration.between(notification.getCreatedAt(), head.getCreatedAt()).abs().compareTo(window) <= 0;

            if (sameType && withinWindow) {
                currentGroup.add(notification);
            } else {
                results.add(toDigestItem(currentGroup));
                currentGroup = new ArrayList<>();
                currentGroup.add(notification);
            }
        }

        if (!currentGroup.isEmpty()) {
            results.add(toDigestItem(currentGroup));
        }

        return Collections.unmodifiableList(results);
    }

    private static NotificationDigestItem toDigestItem(final List<Notification> group) {
        Notification head = group.get(0);
        if (group.size() == 1) {
            return new NotificationDigestItem(
                    head.getId().toString(),
                    head.getEventType(),
                    head.getTitle(),
                    head.getBody(),
                    1,
                    head.isRead(),
                    head.getCreatedAt(),
                    List.of(head.getId())
            );
        }

        String key = head.getEventType() + "_" + head.getCreatedAt().toEpochMilli();
        String title = group.size() + " avisos de " + head.getEventType();
        String summary = "Último: " + head.getTitle() + " — " + head.getBody();
        boolean allRead = group.stream().allMatch(Notification::isRead);
        Instant latestTime = head.getCreatedAt();
        List<UUID> ids = group.stream().map(Notification::getId).toList();

        return new NotificationDigestItem(
                key,
                head.getEventType(),
                title,
                summary,
                group.size(),
                allRead,
                latestTime,
                ids
        );
    }
}

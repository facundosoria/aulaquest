package com.utn.socialnotifications.notifications;

import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;

/** Builds bell rows owned by the test organization, for tests that do not care about tenancy. */
public final class NotificationFixtures {

    private NotificationFixtures() {
    }

    /**
     * Builds a user notification in {@link Organizations#ORG_A}.
     *
     * @param id notification id.
     * @param ownerId owner.
     * @param title title.
     * @param body body.
     * @param read read flag.
     * @param createdAt creation time.
     * @param targetUrl deep link.
     * @return the notification.
     */
    public static UserNotification userNotification(final UUID id, final UUID ownerId, final String title,
                                                    final String body, final boolean read, final Instant createdAt,
                                                    final String targetUrl) {
        return userNotification(Organizations.ORG_A, id, ownerId, title, body, read, createdAt, targetUrl);
    }

    /**
     * Builds a user notification in an organization.
     *
     * @param organizationId owning organization.
     * @param id notification id.
     * @param ownerId owner.
     * @param title title.
     * @param body body.
     * @param read read flag.
     * @param createdAt creation time.
     * @param targetUrl deep link.
     * @return the notification.
     */
    public static UserNotification userNotification(final UUID organizationId, final UUID id, final UUID ownerId,
                                                    final String title, final String body, final boolean read,
                                                    final Instant createdAt, final String targetUrl) {
        final UserNotification notification = UserNotification.forEventScoped(id,
                new NotificationOwner(ownerId, organizationId), title, body, targetUrl, createdAt, null);
        notification.setRead(read);
        return notification;
    }

    /**
     * Builds a legacy notification in {@link Organizations#ORG_A}.
     *
     * @param id notification id.
     * @param eventId source event id.
     * @param eventType source event type.
     * @param recipientId recipient.
     * @param content rendered content.
     * @param read read flag.
     * @param createdAt creation time.
     * @return the notification.
     */
    public static Notification notification(final UUID id, final UUID eventId, final String eventType,
                                            final UUID recipientId, final NotificationContent content,
                                            final boolean read, final Instant createdAt) {
        final Notification notification = Notification.forOwner(id, eventId, eventType,
                new NotificationOwner(recipientId, Organizations.ORG_A), content, createdAt);
        if (read) {
            notification.markRead();
        }
        return notification;
    }
}

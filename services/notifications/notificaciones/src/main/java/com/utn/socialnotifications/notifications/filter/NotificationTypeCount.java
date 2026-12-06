package com.utn.socialnotifications.notifications.filter;

/**
 * Bell totals of one user for one notification type.
 *
 * @param notificationType stored type, {@code null} for legacy rows.
 * @param total active notifications of that type.
 * @param unread unread ones among them.
 */
public record NotificationTypeCount(String notificationType, long total, long unread) {

    /**
     * Adds two counts. The result carries no type: it stands for a category.
     *
     * @param other count to add.
     * @return the sum.
     */
    public NotificationTypeCount plus(final NotificationTypeCount other) {
        return new NotificationTypeCount(null, total + other.total(), unread + other.unread());
    }
}

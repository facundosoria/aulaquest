package com.utn.socialnotifications.notifications.useraccount;

import com.utn.socialnotifications.notifications.model.UserNotification;
import java.util.Locale;

/**
 * Classifies a user notification into one of the functional categories for 1:1 dispatch.
 */
public final class NotificationClassifier {

    private NotificationClassifier() {
        // Utility class.
    }

    /**
     * Classifies a notification into a functional category.
     *
     * @param notification user notification to classify.
     * @return the classified functional category, or SYSTEM as default.
     */
    public static NotificationCategory classify(final UserNotification notification) {
        if (notification == null) {
            return NotificationCategory.SYSTEM;
        }

        String type = notification.getNotificationType() != null
                ? notification.getNotificationType().toUpperCase(Locale.ROOT) : "";
        String targetUrl = notification.getTargetUrl() != null ? notification.getTargetUrl() : "";

        if (type.startsWith("COMMUNITY_")) {
            return NotificationCategory.COMMUNITY;
        }

        if (notification.getDesafioId() != null
                || type.startsWith("CHALLENGE_")
                || type.startsWith("RANKING_")) {
            return NotificationCategory.CHALLENGES;
        }

        if (notification.getTradeItemId() != null
                || type.contains("TRADE")
                || type.contains("AUCTION")) {
            return NotificationCategory.MARKET;
        }

        if (targetUrl.contains("/chat")
                || type.startsWith("CHAT_")) {
            return NotificationCategory.CHAT;
        }

        if (notification.getActionType() != null
                || type.contains("ALERT")
                || type.contains("RISK")
                || type.contains("INACTIVITY")
                || type.contains("EXPIRING")) {
            return NotificationCategory.ALERTS;
        }

        return NotificationCategory.SYSTEM;
    }
}

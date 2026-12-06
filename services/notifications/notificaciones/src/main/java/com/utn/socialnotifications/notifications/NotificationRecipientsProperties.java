package com.utn.socialnotifications.notifications;

import java.util.List;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Admin users that receive the admin alerts.
 *
 * @param adminUserIds admin user identifiers.
 */
@ConfigurationProperties(prefix = "app.notifications.recipients")
public record NotificationRecipientsProperties(@DefaultValue List<UUID> adminUserIds) {
}

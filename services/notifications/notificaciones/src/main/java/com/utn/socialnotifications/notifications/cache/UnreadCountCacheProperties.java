package com.utn.socialnotifications.notifications.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configurable settings for the unread notification counter cache.
 *
 * @param unreadTtl time-to-live applied to every {@code notifications:unread_count:{userId}} key,
 *                  refreshed on every write. Bound from {@code app.notifications.cache.unread-ttl}.
 */
@ConfigurationProperties(prefix = "app.notifications.cache")
@SuppressWarnings("PMD.CommentSize")
public record UnreadCountCacheProperties(@DefaultValue("24h") Duration unreadTtl) {
}

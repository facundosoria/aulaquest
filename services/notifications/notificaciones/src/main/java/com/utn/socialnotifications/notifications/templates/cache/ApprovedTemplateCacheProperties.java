package com.utn.socialnotifications.notifications.templates.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configurable settings for the approved-template cache (G02-T10).
 *
 * @param ttl time-to-live applied to every cached approved template, refreshed on every write.
 *            Bound from {@code app.notifications.templates.cache.ttl}.
 */
@ConfigurationProperties(prefix = "app.notifications.templates.cache")
@SuppressWarnings("PMD.CommentSize")
public record ApprovedTemplateCacheProperties(@DefaultValue("24h") Duration ttl) {
}

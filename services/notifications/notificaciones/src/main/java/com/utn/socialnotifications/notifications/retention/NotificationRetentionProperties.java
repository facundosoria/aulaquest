package com.utn.socialnotifications.notifications.retention;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties for in-app user notifications retention.
 *
 * @param enabled whether the automated purge job runs.
 * @param retentionDays days to keep read notifications before purging (default 90).
 */
@ConfigurationProperties(prefix = "app.notifications.retention")
public record NotificationRetentionProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("90") int retentionDays) {

    /** Default retention days for read notifications. */
    public static final int DEFAULT_RETENTION_DAYS = 90;

    /**
     * Backward-compatible constructor when properties are omitted.
     */
    public NotificationRetentionProperties() {
        this(true, DEFAULT_RETENTION_DAYS);
    }
}

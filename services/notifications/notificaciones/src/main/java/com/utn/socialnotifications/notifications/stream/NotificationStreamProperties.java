package com.utn.socialnotifications.notifications.stream;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bounds for the bell's server-sent event connection.
 *
 * @param timeout how long an emitter stays open, in milliseconds.
 *                Bound from {@code app.notifications.stream.timeout}.
 * @param heartbeatInterval how often a keep-alive comment is written, in milliseconds.
 *                          Bound from {@code app.notifications.stream.heartbeat-interval}.
 * @param maxEmittersPerUser maximum simultaneous active SSE connections allowed per user.
 *                           Bound from {@code app.notifications.stream.max-emitters-per-user}.
 */
@ConfigurationProperties(prefix = "app.notifications.stream")
@SuppressWarnings("PMD.CommentSize")
public record NotificationStreamProperties(
        @DefaultValue("1800000") long timeout,
        @DefaultValue("25000") long heartbeatInterval,
        @DefaultValue("5") int maxEmittersPerUser) {

    /** Default maximum simultaneous active SSE connections allowed per user. */
    public static final int DEFAULT_MAX_EMITTERS_PER_USER = 5;

    /**
     * Canonical constructor with explicit binding annotation for Spring Boot.
     *
     * @param timeout how long an emitter stays open, in milliseconds.
     * @param heartbeatInterval how often a keep-alive comment is written, in milliseconds.
     * @param maxEmittersPerUser maximum simultaneous active SSE connections allowed per user.
     */
    @ConstructorBinding
    public NotificationStreamProperties {
    }

    /**
     * Backward-compatible constructor when maxEmittersPerUser is omitted.
     *
     * @param streamTimeout how long an emitter stays open, in milliseconds.
     * @param heartbeatMs how often a keep-alive comment is written, in milliseconds.
     */
    public NotificationStreamProperties(final long streamTimeout, final long heartbeatMs) {
        this(streamTimeout, heartbeatMs, DEFAULT_MAX_EMITTERS_PER_USER);
    }
}

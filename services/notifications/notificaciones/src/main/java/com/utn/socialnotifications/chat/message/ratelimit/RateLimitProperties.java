package com.utn.socialnotifications.chat.message.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How hard one author may push the send path, read from {@code app.chat.rate-limit}.
 *
 * <p>The limit is counted per author and not per channel on purpose: the abuse being stopped is
 * flooding the service, so every channel the author writes to draws from the same budget. With the
 * defaults an author may send 10 messages every 5 seconds, as HU3/13 asks, far above what a person types and far
 * below what a flood costs.</p>
 *
 * @param enabled whether the limit is applied; false hands the pipeline the unlimited limiter.
 * @param max messages one author may send inside one window before being refused.
 * @param window length of the counting window, which is also the lifetime of the counter key.
 */
@ConfigurationProperties(prefix = "app.chat.rate-limit")
@SuppressWarnings("PMD.CommentSize")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("10") int max,
        @DefaultValue("PT5S") Duration window) {
}

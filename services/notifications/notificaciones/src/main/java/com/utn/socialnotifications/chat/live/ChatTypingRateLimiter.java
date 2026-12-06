package com.utn.socialnotifications.chat.live;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Limits typing frames to one per person and channel inside a small window.
 *
 * <p>"Started typing" and "stopped typing" count apart: a stop is told even when the start of a
 * moment ago used the window up, but a person cannot repeat stops faster than the window either.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatTypingRateLimiter {

    /** Last accepted start frame by person and channel. */
    private final Cache<String, Instant> lastFrames;

    /** Last accepted stop frame by person and channel. */
    private final Cache<String, Instant> lastStops;

    /** Window length. */
    private final Duration window;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the limiter.
     *
     * @param rateWindow window between accepted frames.
     * @param serviceClock clock.
     */
    public ChatTypingRateLimiter(@Value("${app.chat.typing.rate-window:PT2S}") final Duration rateWindow,
                                 final Clock serviceClock) {
        this.window = rateWindow == null ? Duration.ofSeconds(2) : rateWindow;
        this.clock = serviceClock;
        this.lastFrames = Caffeine.newBuilder().expireAfterWrite(window).build();
        this.lastStops = Caffeine.newBuilder().expireAfterWrite(window).build();
    }

    /**
     * Returns whether this "started typing" frame may be sent.
     *
     * @param userId person typing.
     * @param channelId channel.
     * @return true when the frame is outside the rate window.
     */
    public boolean allow(final UUID userId, final UUID channelId) {
        return accept(lastFrames, userId, channelId);
    }

    /**
     * Returns whether this "stopped typing" frame may be sent.
     *
     * <p>A stop is dropped only when it repeats an earlier stop with no start in between: that one
     * says nothing new, and it is what a flood of stops looks like. A stop that follows a start the
     * limiter accepted after the last stop is always told, however close that last stop was, because
     * otherwise the others would keep seeing "typing" until the indicator expires.</p>
     *
     * @param userId person who stopped.
     * @param channelId channel.
     * @return true when the stop says something new or no stop was accepted inside the window.
     */
    public boolean allowStop(final UUID userId, final UUID channelId) {
        final String key = userId + ":" + channelId;
        final Instant now = clock.instant();
        final Instant previousStop = lastStops.getIfPresent(key);
        if (previousStop != null && previousStop.plus(window).isAfter(now)) {
            final Instant lastStart = lastFrames.getIfPresent(key);
            if (lastStart == null || !lastStart.isAfter(previousStop)) {
                return false;
            }
        }
        lastStops.put(key, now);
        return true;
    }

    private boolean accept(final Cache<String, Instant> frames, final UUID userId, final UUID channelId) {
        final String key = userId + ":" + channelId;
        final Instant now = clock.instant();
        final Instant previous = frames.getIfPresent(key);
        if (previous != null && previous.plus(window).isAfter(now)) {
            return false;
        }
        frames.put(key, now);
        return true;
    }
}

package ar.edu.utn.frc.tup.p4.community.posts.services;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides whether a thread read counts as a view: never the author, and
 * once per reader and window.
 */
@Component
public class ThreadViewCounter {

    /** Readers remembered at once; the oldest are dropped first. */
    private static final long MAX_ENTRIES = 100_000L;

    /** Readers already counted per post inside the window. */
    private final Cache<ViewKey, Boolean> counted;

    /**
     * Creates the counter with the configured window.
     *
     * @param window time a reader's view is not counted again
     */
    @Autowired
    public ThreadViewCounter(@Value("${app.posts.view-window:30m}") final Duration window) {
        this(window, Ticker.systemTicker());
    }

    // Each instance remembers its own readers: behind several instances a reader can
    // count once per instance and window, which still bounds reloads and repeats.
    ThreadViewCounter(final Duration window, final Ticker ticker) {
        if (window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("app.posts.view-window must be positive; got " + window);
        }
        this.counted = Caffeine.newBuilder()
                .expireAfterWrite(window)
                .maximumSize(MAX_ENTRIES)
                .ticker(ticker)
                .build();
    }

    /**
     * Tells whether this read counts, and remembers the reader when it does.
     *
     * @param postId post being read
     * @param readerId reader, or null without identity
     * @param authorId author of the post
     * @return true only for a reader other than the author not counted in the window
     */
    public boolean shouldCount(final UUID postId, final UUID readerId, final UUID authorId) {
        if (readerId == null || readerId.equals(authorId)) {
            return false;
        }
        return counted.asMap().putIfAbsent(new ViewKey(postId, readerId), Boolean.TRUE) == null;
    }

    private record ViewKey(UUID postId, UUID readerId) {
    }
}

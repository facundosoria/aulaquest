package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ThreadViewCounterTest {

    private static final Duration WINDOW = Duration.ofMinutes(30);

    private final AtomicLong nanos = new AtomicLong();

    private final UUID postId = UUID.randomUUID();

    private final UUID authorId = UUID.randomUUID();

    private final UUID viewerId = UUID.randomUUID();

    private ThreadViewCounter counter;

    @BeforeEach
    void setUp() {
        final Ticker ticker = nanos::get;
        counter = new ThreadViewCounter(WINDOW, ticker);
    }

    @Test
    void theAuthorNeverCountsAsAView() {
        assertThat(counter.shouldCount(postId, authorId, authorId)).isFalse();
        assertThat(counter.shouldCount(postId, authorId, authorId)).isFalse();
    }

    @Test
    void aViewerCountsOncePerWindow() {
        assertThat(counter.shouldCount(postId, viewerId, authorId)).isTrue();
        assertThat(counter.shouldCount(postId, viewerId, authorId)).isFalse();

        nanos.addAndGet(WINDOW.plusSeconds(1).toNanos());

        assertThat(counter.shouldCount(postId, viewerId, authorId)).isTrue();
    }

    @Test
    void differentViewersAndPostsCountSeparately() {
        assertThat(counter.shouldCount(postId, viewerId, authorId)).isTrue();
        assertThat(counter.shouldCount(postId, UUID.randomUUID(), authorId)).isTrue();
        assertThat(counter.shouldCount(UUID.randomUUID(), viewerId, authorId)).isTrue();
    }

    @Test
    void aViewerWithoutIdentityNeverCounts() {
        assertThat(counter.shouldCount(postId, null, authorId)).isFalse();
    }

    @Test
    void theWindowMustBePositive() {
        assertThatThrownBy(() -> new ThreadViewCounter(Duration.ZERO, nanos::get))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

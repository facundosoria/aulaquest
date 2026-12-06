package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Throttles pending-release evaluation per cohort (issue #112). */
@Component
public class FeedReleaseSweep {

    /** Component logger. */
    private static final Logger LOG = LoggerFactory.getLogger(FeedReleaseSweep.class);

    /** Cohorts swept successfully inside the window. */
    private final Cache<UUID, Boolean> swept;

    /** Sweeps running now, by cohort; an entry lives only while its sweep runs. */
    private final ConcurrentMap<UUID, CompletableFuture<Void>> running = new ConcurrentHashMap<>();

    /** Evaluates and records the releases. */
    private final ChallengeReleaseService releases;

    /** Zero disables both the cache and concurrent-call coalescing. */
    private final boolean enabled;

    /** Maximum time a caller waits for another request's sweep. */
    private final Duration waitTimeout;

    /**
     * Production constructor, on the system ticker.
     *
     * @param challengeReleases release of challenge resolutions (D18)
     * @param ttl window during which a completed sweep is reused
     * @param maximumWait longest wait for another request's sweep
     */
    @Autowired
    public FeedReleaseSweep(final ChallengeReleaseService challengeReleases,
            @Value("${app.challenges.release-sweep-ttl:5s}") final Duration ttl,
            @Value("${app.challenges.release-sweep-wait-timeout:1s}") final Duration maximumWait) {
        this(challengeReleases, ttl, maximumWait, Ticker.systemTicker());
    }

    /**
     * Constructor with an explicit ticker, for tests.
     *
     * @param challengeReleases release of challenge resolutions (D18)
     * @param ttl window during which a completed sweep is reused
     * @param ticker time source of the window
     */
    FeedReleaseSweep(final ChallengeReleaseService challengeReleases, final Duration ttl, final Ticker ticker) {
        this(challengeReleases, ttl, Duration.ofSeconds(1), ticker);
    }

    FeedReleaseSweep(final ChallengeReleaseService challengeReleases, final Duration ttl,
            final Duration maximumWait, final Ticker ticker) {
        if (ttl.isNegative()) {
            throw new IllegalArgumentException("release sweep TTL must not be negative");
        }
        if (maximumWait.isZero() || maximumWait.isNegative()) {
            throw new IllegalArgumentException("release sweep wait timeout must be positive");
        }
        this.releases = challengeReleases;
        this.enabled = !ttl.isZero();
        this.waitTimeout = maximumWait;
        this.swept = Caffeine.newBuilder().expireAfterWrite(ttl).ticker(ticker).build();
    }

    /**
     * Sweeps pending releases once per window, with bounded waiting.
     * @param cohortId cohort whose feed is listed
     * @param pending reads challenges with unreleased resolutions
     */
    public void sweep(final UUID cohortId, final Supplier<List<UUID>> pending) {
        if (!enabled) {
            runSweep(cohortId, pending);
            return;
        }
        if (swept.getIfPresent(cohortId) != null) {
            return;
        }
        final CompletableFuture<Void> mine = new CompletableFuture<>();
        final CompletableFuture<Void> other = running.putIfAbsent(cohortId, mine);
        if (other != null) {
            await(cohortId, other);
            return;
        }
        try {
            // Another caller may have finished between the first check and the registration.
            if (swept.getIfPresent(cohortId) == null) {
                runSweep(cohortId, pending);
            }
        } finally {
            running.remove(cohortId);
            mine.complete(null);
        }
    }

    private void runSweep(final UUID cohortId, final Supplier<List<UUID>> pending) {
        try {
            releases.evaluateAll(cohortId, pending.get());
        } catch (final RuntimeException ex) {
            LOG.warn("Pending release sweep of cohort {} failed: {}", cohortId, ex.getMessage());
        } finally {
            if (enabled) {
                swept.put(cohortId, Boolean.TRUE);
            }
        }
    }

    private void await(final UUID cohortId, final CompletableFuture<Void> other) {
        try {
            other.get(waitTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final TimeoutException ex) {
            LOG.warn("Timed out waiting {} for the pending release sweep of cohort {}", waitTimeout, cohortId);
        } catch (final InterruptedException ex) {
            Thread.currentThread().interrupt();
            LOG.warn("Interrupted while waiting for the pending release sweep of cohort {}", cohortId);
        } catch (final ExecutionException ex) {
            LOG.warn("Pending release sweep of cohort {} failed while another request waited: {}",
                    cohortId, ex.getCause().getMessage());
        }
    }
}

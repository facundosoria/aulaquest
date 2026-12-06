package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProvisioningRetryRateLimitedException;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limits how many provisioning retries a professor may request for one
 * challenge inside the configured window. It is an in-memory, per-instance
 * budget: it exists to stop a stuck button from hammering the retry endpoint,
 * not to meter usage across instances. The map is bounded: once it tracks more
 * challenges than {@link #EVICTION_THRESHOLD}, the entries whose window already
 * expired are dropped, so it never grows with the number of challenges ever
 * retried. An eviction racing a retry can let one extra retry through, which is
 * harmless for a best-effort budget.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ProvisioningRetryLimiter {

    /** Tracked challenges above which the expired entries are evicted. */
    static final int EVICTION_THRESHOLD = 1024;

    /** Configuration, source of the budget and its window. */
    private final ChallengeProvisioningProperties properties;

    /** Time source, so the window is testable. */
    private final Clock clock;

    /** Instants of the accepted retries of every challenge. */
    private final Map<String, Deque<Instant>> accepted = new ConcurrentHashMap<>();

    /**
     * Creates the limiter.
     * @param provisioningProperties the provisioning configuration
     * @param timeSource the time source
     */
    public ProvisioningRetryLimiter(ChallengeProvisioningProperties provisioningProperties, Clock timeSource) {
        this.properties = provisioningProperties;
        this.clock = timeSource;
    }

    /**
     * Counts one accepted retry of a challenge.
     * @param challengeId the challenge id
     * @return the instant that identifies the counted retry, to give it back with
     *         {@link #release(String, Instant)} when the conditional requeue loses
     * @throws ProvisioningRetryRateLimitedException when the window budget is already spent
     */
    public Instant acquire(String challengeId) {
        Instant now = clock.instant();
        Duration window = properties.getRetryWindow();
        int limit = Math.max(1, properties.getRetriesPerWindow());
        if (accepted.size() > EVICTION_THRESHOLD) {
            evictExpired(now, window);
        }
        Deque<Instant> instants = accepted.computeIfAbsent(challengeId, key -> new ArrayDeque<>());
        synchronized (instants) {
            pruneExpired(instants, now, window);
            if (instants.size() >= limit) {
                Instant oldest = instants.peekFirst();
                long retryAfterSeconds = Math.max(1L,
                        Duration.between(now, oldest.plus(window)).getSeconds());
                throw new ProvisioningRetryRateLimitedException(challengeId, (int) retryAfterSeconds);
            }
            instants.addLast(now);
        }
        return now;
    }

    /**
     * Gives back a retry counted by {@link #acquire(String)}. It is called when
     * the conditional requeue of the challenge loses, so that lost race consumes
     * no rate-limit capacity even though the budget was checked and reserved
     * before touching the row.
     * @param challengeId the challenge id
     * @param token the instant returned by {@link #acquire(String)}
     */
    public void release(String challengeId, Instant token) {
        Deque<Instant> instants = accepted.get(challengeId);
        if (instants == null || token == null) {
            return;
        }
        synchronized (instants) {
            instants.removeLastOccurrence(token);
        }
    }

    private void evictExpired(Instant now, Duration window) {
        accepted.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                pruneExpired(entry.getValue(), now, window);
                return entry.getValue().isEmpty();
            }
        });
    }

    /**
     * Returns how many challenges the limiter tracks.
     * @return the number of tracked challenges
     */
    int trackedChallenges() {
        return accepted.size();
    }

    private static void pruneExpired(Deque<Instant> instants, Instant now, Duration window) {
        while (!instants.isEmpty() && !instants.peekFirst().plus(window).isAfter(now)) {
            instants.removeFirst();
        }
    }
}

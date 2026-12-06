package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingEconomicOutcomeResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;

/**
 * Per-attempt in-memory cache of raw Accounting economic-outcome snapshots.
 */
@RequiredArgsConstructor
public final class EconomicOutcomeSnapshotCache {
    /** Minimum seconds between remote reads for one attempt; 0 disables it. */
    static final String MIN_INTERVAL_PROPERTY =
            "app.accounting.economic-outcome.min-interval-seconds";
    /** Default cache window in seconds. */
    private static final long DEFAULT_MIN_INTERVAL_SECONDS = 30L;
    /** Upper bound of tracked attempts before expired entries are evicted. */
    private static final int MAX_TRACKED_ATTEMPTS = 10_000;

    /** Clock used for cache expiration checks. */
    private final Clock clock;
    /** Configuration source for the cache window. */
    private final Environment environment;
    /** Cached snapshots per attempt. */
    private final Map<UUID, CachedSnapshot> snapshots = new ConcurrentHashMap<>();

    /**
     * Returns a cached snapshot within the window, or fetches a fresh one.
     *
     * @param attemptId attempt identifier
     * @param loader remote fetch supplier
     * @return raw Accounting snapshot, or empty when the remote read fails
     */
    public Optional<AccountingEconomicOutcomeResponse> getOrFetch(
            UUID attemptId,
            Supplier<Optional<AccountingEconomicOutcomeResponse>> loader) {
        long window = environment.getProperty(
                MIN_INTERVAL_PROPERTY, Long.class, DEFAULT_MIN_INTERVAL_SECONDS);
        if (window <= 0) {
            return loader.get();
        }
        Instant now = clock.instant();
        CachedSnapshot cached = snapshots.get(attemptId);
        if (cached != null && cached.fetchedAt().plusSeconds(window).isAfter(now)) {
            return Optional.of(cached.snapshot());
        }
        Optional<AccountingEconomicOutcomeResponse> fetched = loader.get();
        if (fetched.isPresent()) {
            if (snapshots.size() >= MAX_TRACKED_ATTEMPTS) {
                snapshots.values().removeIf(
                        entry -> entry.fetchedAt().plusSeconds(window).isBefore(now));
            }
            snapshots.put(attemptId, new CachedSnapshot(fetched.get(), now));
        }
        return fetched;
    }

    /**
     * Raw snapshot and the instant it was fetched.
     *
     * @param snapshot Accounting response
     * @param fetchedAt instant when the response was received
     */
    private record CachedSnapshot(
            AccountingEconomicOutcomeResponse snapshot, Instant fetchedAt) {
    }
}

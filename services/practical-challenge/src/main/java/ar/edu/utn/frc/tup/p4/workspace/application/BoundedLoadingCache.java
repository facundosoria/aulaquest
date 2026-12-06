package ar.edu.utn.frc.tup.p4.workspace.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/**
 * Small thread-safe cache with a bounded size, least-recently-used eviction,
 * an optional time to live and single-flight loading: concurrent callers that
 * miss on the same key share one load. A failed load is never cached and its
 * failure belongs to the caller that ran the loader: a caller that was only
 * waiting for it runs its own loader once instead of inheriting a failure that
 * may come from another caller's inputs (for example another cohort's
 * credentials).
 *
 * @param <K> the key type
 * @param <V> the value type
 */
@SuppressWarnings("PMD.CommentSize")
final class BoundedLoadingCache<K, V> {

    /** Failures of other callers' loads a waiting caller tolerates before it gives up. */
    private static final int MAX_SHARED_FAILURES = 1;

    /** Maximum number of entries kept. */
    private final int maxEntries;

    /** Lifetime of an entry, or null when entries never expire. */
    private final Duration ttl;

    /** Clock that expires entries. */
    private final Clock clock;

    /** Access-ordered map; every access goes through the monitor of this cache. */
    private final Map<K, Slot<V>> slots = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Creates the cache.
     * @param bound the maximum number of entries kept, at least one
     * @param lifetime the lifetime of an entry, or null when entries never expire
     * @param time the clock used to expire entries
     */
    BoundedLoadingCache(int bound, Duration lifetime, Clock time) {
        this.maxEntries = Math.max(1, bound);
        this.ttl = lifetime;
        this.clock = time;
    }

    /**
     * Returns the cached value or loads it. Only one caller runs the loader for
     * a key at a time; the others wait for its outcome.
     * @param key the key
     * @param loader the loader, called at most once per miss
     * @return the cached or loaded value
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    V get(K key, Supplier<V> loader) {
        for (int attempt = 0; ; attempt++) {
            Slot<V> slot;
            boolean owner = false;
            synchronized (this) {
                slot = slots.get(key);
                boolean expired = slot != null && slot.isExpired(clock.instant());
                if (expired) {
                    slots.remove(key);
                }
                if (slot == null || expired) {
                    slot = new Slot<>();
                    slots.put(key, slot);
                    owner = true;
                    evictOverflow();
                }
            }
            if (owner) {
                load(key, slot, loader);
                return await(slot);
            }
            try {
                return await(slot);
            } catch (RuntimeException | Error sharedFailure) {
                if (attempt >= MAX_SHARED_FAILURES) {
                    throw sharedFailure;
                }
                // The failed slot was removed by its owner: try again with this caller's own loader.
            }
        }
    }

    /**
     * Returns the number of entries currently held, loading ones included.
     * @return the entry count
     */
    synchronized int size() {
        return slots.size();
    }

    private void load(K key, Slot<V> slot, Supplier<V> loader) {
        try {
            V value = loader.get();
            slot.expiresAt = ttl == null ? Instant.MAX : clock.instant().plus(ttl);
            slot.future.complete(value);
        } catch (RuntimeException | Error failure) {
            synchronized (this) {
                slots.remove(key, slot);
            }
            slot.future.completeExceptionally(failure);
        }
    }

    // The cause is rethrown as is: it already carries the stack trace of the failed load.
    @SuppressWarnings("PMD.PreserveStackTrace")
    private V await(Slot<V> slot) {
        try {
            return slot.future.join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure.getCause() instanceof Error error) {
                throw error;
            }
            throw failure;
        }
    }

    /** Drops the least recently used finished entries until the bound holds. */
    private void evictOverflow() {
        Iterator<Map.Entry<K, Slot<V>>> eldest = slots.entrySet().iterator();
        while (slots.size() > maxEntries && eldest.hasNext()) {
            if (eldest.next().getValue().future.isDone()) {
                eldest.remove();
            }
        }
    }

    /**
     * One cache entry: the pending or finished load of a key.
     * @param <V> the value type
     */
    private static final class Slot<V> {

        /** Outcome of the load. */
        private final CompletableFuture<V> future = new CompletableFuture<>();

        /** Expiry instant, set once the load succeeds; null while it is loading. */
        private volatile Instant expiresAt;

        boolean isExpired(Instant now) {
            return expiresAt != null && !now.isBefore(expiresAt);
        }
    }
}

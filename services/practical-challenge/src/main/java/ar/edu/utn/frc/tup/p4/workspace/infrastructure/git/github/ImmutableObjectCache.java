package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToLongFunction;

/**
 * Bounded, thread-safe, least-recently-used cache for git objects that are
 * addressed by their own sha (blobs, the tree of a commit, the listing of a
 * frozen commit). A sha identifies its content forever, so an entry can never
 * be stale: the bounds only limit memory. Anything addressed by a moving
 * reference, such as a branch name, must never be put here.
 *
 * @param <V> the type of the cached value
 */
@SuppressWarnings("PMD.CommentSize")
final class ImmutableObjectCache<V> {

    /**
     * Entries in access order, guarded by {@code this}.
     */
    private final Map<String, V> entries = new LinkedHashMap<>(16, 0.75F, true);

    /**
     * Maximum number of entries, zero or less disables the cache.
     */
    private final int maxEntries;

    /**
     * Maximum cumulative weight of the entries.
     */
    private final long maxWeight;

    /**
     * Computes the weight of a value.
     */
    private final ToLongFunction<V> weigher;

    /**
     * Cumulative weight of the current entries, guarded by {@code this}.
     */
    private long weight;

    /**
     * Number of reads answered from the cache, guarded by {@code this}.
     */
    private long hits;

    /**
     * Number of reads the cache could not answer, guarded by {@code this}.
     */
    private long misses;

    /**
     * Creates the cache.
     * @param entryBound the maximum number of entries, zero or less disables it
     * @param weightBound the maximum cumulative weight of the entries
     * @param valueWeigher the weight of a value, such as its length
     */
    ImmutableObjectCache(int entryBound, long weightBound, ToLongFunction<V> valueWeigher) {
        this.maxEntries = entryBound;
        this.maxWeight = weightBound;
        this.weigher = valueWeigher;
    }

    /**
     * Reads an entry and marks it as recently used.
     * @param key the content address, qualified by the repository
     * @return the cached value, or empty when it is not cached
     */
    synchronized Optional<V> get(String key) {
        V value = maxEntries > 0 ? entries.get(key) : null;
        if (value == null) {
            misses++;
            return Optional.empty();
        }
        hits++;
        return Optional.of(value);
    }

    /**
     * Stores an entry, evicting the least recently used ones past the bounds.
     * A value heavier than the whole budget is not stored.
     * @param key the content address, qualified by the repository
     * @param value the immutable value
     */
    synchronized void put(String key, V value) {
        long valueWeight = weigher.applyAsLong(value);
        if (maxEntries <= 0 || valueWeight > maxWeight) {
            return;
        }
        V previous = entries.put(key, value);
        if (previous != null) {
            weight -= weigher.applyAsLong(previous);
        }
        weight += valueWeight;
        Iterator<Map.Entry<String, V>> eldest = entries.entrySet().iterator();
        while ((entries.size() > maxEntries || weight > maxWeight) && eldest.hasNext()) {
            Map.Entry<String, V> evicted = eldest.next();
            weight -= weigher.applyAsLong(evicted.getValue());
            eldest.remove();
        }
    }

    /**
     * Reports the number of cached entries.
     * @return the number of entries
     */
    synchronized int size() {
        return entries.size();
    }

    /**
     * Reports the cumulative weight of the cached entries.
     * @return the weight
     */
    synchronized long totalWeight() {
        return weight;
    }

    /**
     * Reports the reads answered from the cache.
     * @return the number of hits
     */
    synchronized long hitCount() {
        return hits;
    }

    /**
     * Reports the reads the cache could not answer.
     * @return the number of misses
     */
    synchronized long missCount() {
        return misses;
    }
}

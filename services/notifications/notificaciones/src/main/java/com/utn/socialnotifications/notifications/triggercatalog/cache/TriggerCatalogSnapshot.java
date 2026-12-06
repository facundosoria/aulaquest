package com.utn.socialnotifications.notifications.triggercatalog.cache;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Immutable snapshot of the trigger catalog at one point in time.
 *
 * <p>Built per refresh and shared without locks: readers observe the previous
 * snapshot or the new one, never a partial state.
 */
public final class TriggerCatalogSnapshot {

    /** Empty snapshot for a cache that has never been refreshed. */
    private static final TriggerCatalogSnapshot EMPTY_SNAPSHOT = new TriggerCatalogSnapshot(List.of());

    /** Copy-on-write index by trigger id. */
    private final Map<String, TriggerCatalogCacheEntry> byTriggerIdIndex;

    /** Immutable list view of every entry. */
    private final List<TriggerCatalogCacheEntry> entryList;

    /** Data-freshness watermark; empty when the snapshot has no entries. */
    private final Optional<Instant> watermark;

    /**
     * Creates a snapshot from the given entries.
     *
     * @param snapshotEntries catalog entries to freeze into this snapshot.
     */
    private TriggerCatalogSnapshot(final List<TriggerCatalogCacheEntry> snapshotEntries) {
        Map<String, TriggerCatalogCacheEntry> index = new ConcurrentHashMap<>();
        for (TriggerCatalogCacheEntry entry : snapshotEntries) {
            index.put(entry.triggerId(), entry);
        }
        this.byTriggerIdIndex = Collections.unmodifiableMap(index);
        this.entryList = List.copyOf(snapshotEntries);
        this.watermark = snapshotEntries.stream()
                .map(TriggerCatalogCacheEntry::updatedAt)
                .max(Instant::compareTo);
    }

    /**
     * Returns the empty snapshot shared by fresh caches.
     *
     * @return empty immutable snapshot.
     */
    public static TriggerCatalogSnapshot empty() {
        return EMPTY_SNAPSHOT;
    }

    /**
     * Freezes the given entries into a new snapshot.
     *
     * @param entries entries to include; may be empty.
     * @return immutable snapshot.
     */
    public static TriggerCatalogSnapshot from(final List<TriggerCatalogCacheEntry> entries) {
        return new TriggerCatalogSnapshot(entries);
    }

    /**
     * Returns the snapshot entries.
     *
     * @return unmodifiable list view of every entry.
     */
    public List<TriggerCatalogCacheEntry> entries() {
        return entryList;
    }

    /**
     * Returns the data-freshness watermark of this snapshot.
     *
     * @return the maximum entry {@code updatedAt}, empty when no entries.
     */
    public Optional<Instant> getWatermark() {
        return watermark;
    }

    /**
     * Looks up an entry by trigger id.
     *
     * @param triggerId trigger business key.
     * @return the matching entry, or empty when the key is absent or null.
     */
    public Optional<TriggerCatalogCacheEntry> byTriggerId(final String triggerId) {
        if (triggerId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byTriggerIdIndex.get(triggerId));
    }
}

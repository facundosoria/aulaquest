package com.utn.socialnotifications.notifications.triggercatalog.cache;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Lock-free read cache for the trigger catalog.
 *
 * <p>Holds a single volatile immutable snapshot that {@link #refresh(List)} replaces atomically:
 * readers always observe either the previous snapshot or the new one, never a partial state,
 * without acquiring locks. Empty snapshots are valid and safe.
 *
 * <p>Every refresh is guarded by a data-freshness watermark: the incoming snapshot is applied
 * only when it is not older than the held one (compare-and-set on the snapshot reference), so a
 * late after-commit callback cannot overwrite newer data. A cold cache accepts any incoming
 * snapshot, empty or not; once populated, an empty incoming snapshot is rejected instead of
 * clobbering held data, since catalog rows are never hard-deleted.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TriggerCatalogCache {

    /** Name of the timer recording every refresh duration. */
    private static final String REFRESH_TIMER_NAME = "app.cache.trigger_catalog.refresh";

    /** Timer recording refresh latency as runtime evidence. */
    private final Timer refreshTimer;

    /** Metrics registry used to start refresh samples. */
    private final MeterRegistry meterRegistry;

    /** Current immutable snapshot; replaced atomically on every accepted refresh. */
    private volatile TriggerCatalogSnapshot snapshot;

    /**
     * Creates an empty cache.
     *
     * @param registry metrics registry for the refresh timer.
     */
    public TriggerCatalogCache(final MeterRegistry registry) {
        this.meterRegistry = registry;
        this.refreshTimer = Timer.builder(REFRESH_TIMER_NAME).register(registry);
        this.snapshot = TriggerCatalogSnapshot.empty();
    }

    /**
     * Returns the current catalog entries.
     *
     * @return unmodifiable list view of the current snapshot.
     */
    public List<TriggerCatalogCacheEntry> getEntries() {
        return snapshot.entries();
    }

    /**
     * Atomically swaps the current snapshot with one built from the given entries, unless the
     * incoming snapshot is older than the held one.
     *
     * <p>Concurrent readers keep seeing the previous snapshot until the swap is complete. A
     * refresh carrying data older than the held snapshot is skipped, so out-of-order
     * after-commit callbacks cannot regress the cache. The refresh timer records the attempt
     * duration either way.
     *
     * @param entries new catalog entries; may be empty.
     */
    public void refresh(final List<TriggerCatalogCacheEntry> entries) {
        Timer.Sample sample = Timer.start(meterRegistry);
        TriggerCatalogSnapshot incoming = TriggerCatalogSnapshot.from(entries);
        synchronized (this) {
            if (shouldApply(incoming, snapshot)) {
                this.snapshot = incoming;
            }
        }
        sample.stop(refreshTimer);
    }

    /**
     * Decides whether an incoming snapshot may replace the held one.
     *
     * <p>A cold cache (nothing held yet) always accepts the incoming snapshot, empty or not.
     * Once the cache holds data, an incoming empty snapshot is rejected: catalog rows are
     * never hard-deleted (append-through-service repository), so a populated cache can never
     * legitimately regress to empty, and accepting one would only mean a late/out-of-order
     * rebuild clobbering newer data. Otherwise the swap is allowed only when the incoming
     * watermark is not older than the current watermark.
     *
     * @param incoming snapshot to apply.
     * @param current snapshot currently held.
     * @return {@code true} when the incoming snapshot must be applied.
     */
    private static boolean shouldApply(final TriggerCatalogSnapshot incoming,
                                       final TriggerCatalogSnapshot current) {
        Optional<Instant> currentWatermark = current.getWatermark();
        if (currentWatermark.isEmpty()) {
            return true;
        }
        Optional<Instant> incomingWatermark = incoming.getWatermark();
        return incomingWatermark.isPresent()
                && incomingWatermark.get().compareTo(currentWatermark.get()) >= 0;
    }

    /**
     * Looks up an entry by trigger id on the current snapshot.
     *
     * @param triggerId trigger business key.
     * @return the matching entry, or empty when absent.
     */
    public Optional<TriggerCatalogCacheEntry> lookup(final String triggerId) {
        return snapshot.byTriggerId(triggerId);
    }
}

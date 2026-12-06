package com.utn.socialnotifications.notifications.triggercatalog.routing;

import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Resolves an incoming event type to its configured trigger using the in-memory catalog
 * (G02-T12). The lookup is local and must never hit the database per event (ROUTE-02/03).
 *
 * <p>An unknown or inactive trigger yields a normal {@link TriggerRoutingDecision}; only an
 * unexpected runtime failure (e.g. a corrupted cache) propagates as an exception, keeping
 * technical failures distinguishable from expected configuration outcomes (ROUTE-13).</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TriggerResolver {

    /** Read cache of the trigger catalog. */
    private final TriggerCatalogCache cache;

    /**
     * Creates the resolver.
     *
     * @param catalogCache read cache of the trigger catalog.
     */
    public TriggerResolver(final TriggerCatalogCache catalogCache) {
        this.cache = catalogCache;
    }

    /**
     * Resolves the routing decision for an event type.
     *
     * @param eventType event type from the common event envelope.
     * @return the routing decision; never {@code null}.
     */
    public TriggerRoutingDecision resolve(final String eventType) {
        Optional<TriggerCatalogCacheEntry> entry = cache.lookup(eventType);
        if (entry.isEmpty()) {
            return new TriggerRoutingDecision.Unknown();
        }
        TriggerCatalogCacheEntry trigger = entry.get();
        if (trigger.status() != TriggerStatus.ACTIVO) {
            return new TriggerRoutingDecision.Inactive(trigger.triggerId());
        }
        return new TriggerRoutingDecision.Active(trigger.triggerId(), trigger.templateId(), trigger.channel());
    }
}

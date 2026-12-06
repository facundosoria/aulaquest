package com.utn.socialnotifications.notifications.triggercatalog.routing;

import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Preloads the in-memory trigger catalog once the application is ready (G02-T12).
 *
 * <p>Without it, a freshly started instance would serve runtime lookups from an empty cache and
 * discard every event until the catalog is read. Delegating to {@link TriggerCatalogService#list()}
 * reuses the cache-first rebuild-from-database path (G02-T10/T11).</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TriggerCatalogWarmUp {

    /** Catalog service exposing the cache-first listing. */
    private final TriggerCatalogService catalogService;

    /**
     * Creates the warm-up loader.
     *
     * @param service catalog service exposing the cache-first listing.
     */
    public TriggerCatalogWarmUp(final TriggerCatalogService service) {
        this.catalogService = service;
    }

    /**
     * Loads the trigger catalog into the cache on startup.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        catalogService.list();
    }
}

package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.ProcessedEventRegistry;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory idempotency registry for the reference consumer of the
 * administration domain events (US-02 T4).
 *
 * <p>The durable processed-event store used by the production consumers is
 * defined in US-08 (reporting.processed_event); this registry validates the
 * Outbox to Kafka consume cycle locally without depending on that table.
 */
@Component
public final class InMemoryProcessedEventRegistry implements ProcessedEventRegistry {

    /** Event ids already accepted by the reference consumer. */
    private final Set<String> processedEventIds;

    /** Last accepted version per parameter key. */
    private final Map<String, Integer> lastVersionByParamKey;

    /**
     * Creates a new empty registry.
     */
    public InMemoryProcessedEventRegistry() {
        processedEventIds = ConcurrentHashMap.newKeySet();
        lastVersionByParamKey = new ConcurrentHashMap<>();
    }

    @Override
    public synchronized boolean shouldProcess(String eventId, String paramKey, Integer version) {
        if (eventId == null || eventId.isBlank()) {
            return false;
        }
        if (processedEventIds.contains(eventId)) {
            return false;
        }
        Integer lastVersion = paramKey != null ? lastVersionByParamKey.get(paramKey) : null;
        if (version != null && lastVersion != null && version <= lastVersion) {
            return false;
        }
        processedEventIds.add(eventId);
        if (paramKey != null && version != null) {
            lastVersionByParamKey.merge(paramKey, version, Math::max);
        }
        return true;
    }

    @Override
    public int processedCount() {
        return processedEventIds.size();
    }
}

package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.JsonNode;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/** Reconciles at startup without overwriting newer Kafka values. */
@RequiredArgsConstructor
public class DynamicParameterBootstrap {

    /** Startup-only external read. */
    private final DynamicParameterClient client;
    /** Known keys. */
    private final ParameterCatalog catalog;
    /** Target shared with the Kafka listener. */
    private final DynamicParameterCache cache;
    /** Recoverable startup diagnostics. */
    private final ParameterDiagnostics diagnostics;

    /** A failed cold read leaves local/factory values available. */
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        try {
            for (JsonNode row : client.currentValues()) {
                reconcile(row);
            }
        } catch (ParUnavailableException exception) {
            diagnostics.warn("reconcile-failed");
        }
    }

    /** Merges a known SYSTEM entry using its actual remote version.
     * @param row one Backoffice parameter
     */
    private void reconcile(JsonNode row) {
        String key = row.path("key").asText("");
        if (catalog.declaration(key).isEmpty()) {
            return;
        }
        JsonNode version = row.path("version");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() <= 0
                || !"SYSTEM".equals(row.path("parameter_type").asText())) {
            diagnostics.warn("snapshot-invalid", key);
            return;
        }
        cache.apply(key, row.path("value"), version.longValue(), "ACTIVE".equals(row.path("status").asText()));
    }
}

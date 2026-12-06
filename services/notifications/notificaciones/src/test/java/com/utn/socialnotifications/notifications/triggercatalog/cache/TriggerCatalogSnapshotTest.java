package com.utn.socialnotifications.notifications.triggercatalog.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class TriggerCatalogSnapshotTest {

    private TriggerCatalogCacheEntry entry(final String triggerId) {
        return new TriggerCatalogCacheEntry(
                triggerId,
                "Nuevo desafio publicado",
                "TPL_APROBADA",
                TriggerStatus.ACTIVO,
                TriggerChannel.IN_APP,
                "admin-1",
                Instant.parse("2026-09-01T10:00:00Z")
        );
    }

    @Test
    void byTriggerIdReturnsEntryForPresentTrigger() {
        TriggerCatalogSnapshot snapshot =
                TriggerCatalogSnapshot.from(List.of(entry("AAA_DESAFIO"), entry("BBB_DESAFIO")));

        assertEquals("AAA_DESAFIO", snapshot.byTriggerId("AAA_DESAFIO").orElseThrow().triggerId());
        assertEquals("BBB_DESAFIO", snapshot.byTriggerId("BBB_DESAFIO").orElseThrow().triggerId());
    }

    @Test
    void byTriggerIdReturnsEmptyForAbsentTrigger() {
        TriggerCatalogSnapshot snapshot = TriggerCatalogSnapshot.from(List.of(entry("AAA_DESAFIO")));

        assertTrue(snapshot.byTriggerId("DESCONOCIDO").isEmpty(),
                "an unmatched trigger id must produce an empty result");
    }

    @Test
    void byTriggerIdReturnsEmptyForNullTriggerKey() {
        TriggerCatalogSnapshot snapshot = TriggerCatalogSnapshot.from(List.of(entry("AAA_DESAFIO")));

        assertTrue(snapshot.byTriggerId(null).isEmpty(),
                "a null trigger id must produce an empty result instead of throwing");
    }
}
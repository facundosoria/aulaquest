package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TriggerResolverTest {

    private final TriggerCatalogCache cache = mock(TriggerCatalogCache.class);
    private final TriggerResolver resolver = new TriggerResolver(cache);

    private static TriggerCatalogCacheEntry entry(final TriggerStatus status) {
        return new TriggerCatalogCacheEntry("CURSO_NUEVO", "Nuevo curso", "TPL_CURSO", status,
                TriggerChannel.IN_APP, "admin-1", Instant.parse("2026-09-01T10:00:00Z"));
    }

    @Test
    void returnsUnknownWhenTheEventTypeIsNotInTheCatalog() {
        when(cache.lookup("EVENTO_DESCONOCIDO")).thenReturn(Optional.empty());

        assertEquals(new TriggerRoutingDecision.Unknown(), resolver.resolve("EVENTO_DESCONOCIDO"));
    }

    @Test
    void returnsInactiveWhenTheTriggerIsDisabled() {
        when(cache.lookup("CURSO_NUEVO")).thenReturn(Optional.of(entry(TriggerStatus.INACTIVO)));

        assertEquals(new TriggerRoutingDecision.Inactive("CURSO_NUEVO"), resolver.resolve("CURSO_NUEVO"));
    }

    @Test
    void returnsActiveWithTemplateAndChannelWhenTheTriggerIsEnabled() {
        when(cache.lookup("CURSO_NUEVO")).thenReturn(Optional.of(entry(TriggerStatus.ACTIVO)));

        assertEquals(new TriggerRoutingDecision.Active("CURSO_NUEVO", "TPL_CURSO", TriggerChannel.IN_APP),
                resolver.resolve("CURSO_NUEVO"));
    }
}

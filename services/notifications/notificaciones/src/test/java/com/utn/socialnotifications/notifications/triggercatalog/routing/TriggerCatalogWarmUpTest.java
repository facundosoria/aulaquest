package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import org.junit.jupiter.api.Test;

class TriggerCatalogWarmUpTest {

    private final TriggerCatalogService service = mock(TriggerCatalogService.class);
    private final TriggerCatalogWarmUp warmUp = new TriggerCatalogWarmUp(service);

    @Test
    void warmsUpTheCacheByListingTheCatalog() {
        warmUp.warmUp();

        verify(service).list();
    }
}

package com.utn.socialnotifications.bienestar.job;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.bienestar.service.WellbeingLivesMaxRefreshService;
import org.junit.jupiter.api.Test;

class WellbeingLivesMaxRefreshJobTest {

    @Test
    void refreshesWhenEnabled() {
        WellbeingLivesMaxRefreshService service = mock(WellbeingLivesMaxRefreshService.class);
        WellbeingLivesMaxRefreshJob job = new WellbeingLivesMaxRefreshJob(service, true);

        job.refresh();

        verify(service).refreshAll();
    }

    @Test
    void doesNothingWhenDisabled() {
        WellbeingLivesMaxRefreshService service = mock(WellbeingLivesMaxRefreshService.class);
        WellbeingLivesMaxRefreshJob job = new WellbeingLivesMaxRefreshJob(service, false);

        job.refresh();

        verifyNoInteractions(service);
    }
}

package com.utn.socialnotifications.notifications.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuctionAlertArchiveJobTest {

    @Test
    void delegatesToArchiveServiceWithCurrentTime() {
        MarketNotificationArchiveService archiveService = mock(MarketNotificationArchiveService.class);
        AuctionAlertArchiveJob job = new AuctionAlertArchiveJob(archiveService);

        job.run();

        verify(archiveService).archiveExpiredAuctions(any(Instant.class));
    }
}

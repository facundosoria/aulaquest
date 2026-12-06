package com.utn.socialnotifications.notifications.service;

import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Scheduled backstop that hides auction alerts after their end timestamp. */
@Component
public class AuctionAlertArchiveJob {

    /** Auction alert archive service. */
    private final MarketNotificationArchiveService archiveService;

    /**
     * Creates the scheduled archive job.
     *
     * @param service archive service.
     */
    public AuctionAlertArchiveJob(final MarketNotificationArchiveService service) {
        this.archiveService = service;
    }

    /** Archives expired auction alerts on a configurable schedule. */
    @Scheduled(cron = "${app.scheduler.auction-archive-cron:0 */5 * * * *}")
    public void run() {
        archiveService.archiveExpiredAuctions(Instant.now());
    }
}

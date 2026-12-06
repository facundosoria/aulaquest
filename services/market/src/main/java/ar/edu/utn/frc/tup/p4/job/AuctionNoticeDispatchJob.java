package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionNoticeDispatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job of the auction notices (US-8395 / Task-11471): dispatches
 * the pending openings and announces the terminal auctions committed by
 * paths without their own notice. Mirrors {@link GoalNotificationDispatchJob}:
 * fixed delay, a kill switch, and any {@link RuntimeException} is logged at
 * {@code WARN} and swallowed so the next tick retries.
 */
@Component
@ConditionalOnProperty(name = "market.auctions.notices.enabled", matchIfMissing = true)
public class AuctionNoticeDispatchJob {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionNoticeDispatchJob.class);

    /** Service performing the sweeps. */
    private final AuctionNoticeDispatchService dispatchService;

    /**
     * Builds the job with its dispatch service collaborator.
     *
     * @param service service performing the sweeps
     */
    public AuctionNoticeDispatchJob(AuctionNoticeDispatchService service) {
        this.dispatchService = service;
    }

    /**
     * Runs one dispatch and one terminal sweep on a fixed delay.
     */
    @Scheduled(fixedDelayString = "${market.auctions.notices.interval-ms:2000}")
    public void dispatchNotices() {
        try {
            dispatchService.dispatchPendingNotices();
            dispatchService.announceTerminalAuctions();
        } catch (RuntimeException ex) {
            LOGGER.warn("Auction notice dispatch tick failed: {}", ex.getMessage(), ex);
        }
    }
}

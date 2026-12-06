package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Expired auction closing job (US-8397, Task-8417). Scheduled entry point
 * mirroring {@link AuctionOpeningJob}: it delegates to
 * {@link AuctionClosureService} and swallows any {@link RuntimeException} it
 * raises, so a single failing tick never kills the scheduler thread.
 *
 * <p>Nothing is kept between ticks: each one selects the open auctions whose
 * {@code ends_at} has been reached, so after a restart the first tick picks up
 * every auction that expired while the service was down.</p>
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled in test properties so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.auctions.closure.enabled", matchIfMissing = true)
public class AuctionClosureJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionClosureJob.class);

    /**
     * Service performing the closing sweep.
     */
    private final AuctionClosureService closureService;

    /**
     * Builds the job with its closing collaborator.
     *
     * @param service service performing the closing sweep
     */
    public AuctionClosureJob(AuctionClosureService service) {
        this.closureService = service;
    }

    /**
     * Runs one closing sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the next
     * tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.auctions.closure.interval-ms:30000}")
    public void closeExpiredAuctions() {
        try {
            closureService.closeExpiredAuctions();
        } catch (RuntimeException ex) {
            LOGGER.warn("Auction closing tick failed: {}", ex.getMessage(), ex);
        }
    }
}

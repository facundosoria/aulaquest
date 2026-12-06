package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionOpeningService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled auction opening job (US-8394 T03, Task-8410). Scheduled entry
 * point mirroring {@link GoalClosureJob}: it delegates to
 * {@link AuctionOpeningService} and swallows any {@link RuntimeException} it
 * raises, so a single failing tick never kills the scheduler thread.
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled in test properties so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.auctions.opening.enabled", matchIfMissing = true)
public class AuctionOpeningJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionOpeningJob.class);

    /**
     * Service performing the opening sweep.
     */
    private final AuctionOpeningService openingService;

    /**
     * Builds the job with its opening collaborator.
     *
     * @param service service performing the opening sweep
     */
    public AuctionOpeningJob(AuctionOpeningService service) {
        this.openingService = service;
    }

    /**
     * Runs one opening sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the next
     * tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.auctions.opening.interval-ms:30000}")
    public void openDueAuctions() {
        try {
            openingService.openDueAuctions();
        } catch (RuntimeException ex) {
            LOGGER.warn("Auction opening tick failed: {}", ex.getMessage(), ex);
        }
    }
}

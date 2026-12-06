package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionSettlementRetryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Settlement retry job (US #8397, Task #8419; decision D3). Scheduled entry
 * point mirroring {@link AuctionWinnerSettlementJob}: it retries the winner
 * steps that got no answer, then closes the auctions whose settlement is
 * complete, and swallows any {@link RuntimeException} so a single failing tick
 * never kills the scheduler thread.
 *
 * <p>Nothing is kept between ticks: each one selects what is due, so after a
 * restart the first tick resumes whatever was left. It shares the kill switch
 * and the interval of the winner settlement job
 * ({@code market.auctions.settlement.*}).</p>
 */
@Component
@ConditionalOnProperty(name = "market.auctions.settlement.enabled", matchIfMissing = true)
public class AuctionSettlementRetryJob {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionSettlementRetryJob.class);

    /** Service performing the retry and closing sweeps. */
    private final AuctionSettlementRetryService retryService;

    /**
     * Builds the job with its collaborator.
     *
     * @param service service performing the sweeps
     */
    public AuctionSettlementRetryJob(AuctionSettlementRetryService service) {
        this.retryService = service;
    }

    /**
     * Runs one retry sweep and one closing sweep on a fixed delay. A failure of
     * the first never skips the second.
     */
    @Scheduled(fixedDelayString = "${market.auctions.settlement.interval-ms:30000}")
    public void retrySettlements() {
        try {
            retryService.retryDueSteps();
        } catch (RuntimeException ex) {
            LOGGER.warn("Settlement retry tick failed: {}", ex.getMessage(), ex);
        }
        try {
            retryService.closeSettledAuctions();
        } catch (RuntimeException ex) {
            LOGGER.warn("Settlement closing tick failed: {}", ex.getMessage(), ex);
        }
    }
}

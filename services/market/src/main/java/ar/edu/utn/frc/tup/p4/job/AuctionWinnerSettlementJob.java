package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionWinnerSettlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Winner settlement job (US #8397, Task #8418). Scheduled entry point
 * mirroring {@link AuctionWinnerEvaluationJob}: it delegates to
 * {@link AuctionWinnerSettlementService} and swallows any
 * {@link RuntimeException} it raises, so a single failing tick never kills the
 * scheduler thread.
 *
 * <p>Nothing is kept between ticks: each one selects the auctions whose
 * settlement can start, so after a restart the first tick resumes whatever was
 * left.</p>
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled in test properties so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.auctions.settlement.enabled", matchIfMissing = true)
public class AuctionWinnerSettlementJob {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerSettlementJob.class);

    /** Service performing the settlement sweep. */
    private final AuctionWinnerSettlementService settlementService;

    /**
     * Builds the job with its settlement collaborator.
     *
     * @param service service performing the settlement sweep
     */
    public AuctionWinnerSettlementJob(AuctionWinnerSettlementService service) {
        this.settlementService = service;
    }

    /**
     * Runs one settlement sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the next
     * tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.auctions.settlement.interval-ms:30000}")
    public void startWinnerSettlements() {
        try {
            settlementService.startSettlements();
        } catch (RuntimeException ex) {
            LOGGER.warn("Winner settlement tick failed: {}", ex.getMessage(), ex);
        }
    }
}

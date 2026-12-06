package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionWinnerEvaluationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Winner evaluation job (US-8397, Task-8418). Scheduled entry point mirroring
 * {@link AuctionClosureJob}: it delegates to
 * {@link AuctionWinnerEvaluationService} and swallows any
 * {@link RuntimeException} it raises, so a single failing tick never kills the
 * scheduler thread.
 *
 * <p>Nothing is kept between ticks: each one selects the auctions in
 * {@code EVALUATING_WINNER} without a registered settlement, so after a
 * restart the first tick picks up whatever was left pending. The auction
 * stays in {@code EVALUATING_WINNER} with its winner and settlement
 * registered until the settlement execution lands.</p>
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled in test properties so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.auctions.winner-evaluation.enabled", matchIfMissing = true)
public class AuctionWinnerEvaluationJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerEvaluationJob.class);

    /**
     * Service performing the evaluation sweep.
     */
    private final AuctionWinnerEvaluationService evaluationService;

    /**
     * Builds the job with its evaluation collaborator.
     *
     * @param service service performing the evaluation sweep
     */
    public AuctionWinnerEvaluationJob(AuctionWinnerEvaluationService service) {
        this.evaluationService = service;
    }

    /**
     * Runs one evaluation sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the next
     * tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.auctions.winner-evaluation.interval-ms:30000}")
    public void evaluateWinners() {
        try {
            evaluationService.evaluateWinners();
        } catch (RuntimeException ex) {
            LOGGER.warn("Auction winner evaluation tick failed: {}", ex.getMessage(), ex);
        }
    }
}

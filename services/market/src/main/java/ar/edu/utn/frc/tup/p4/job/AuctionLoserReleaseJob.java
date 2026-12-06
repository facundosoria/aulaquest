package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Loser release dispatch job (US #8397, Task #8419). Scheduled entry point
 * mirroring {@link AuctionClosureJob}: it delegates to
 * {@link AuctionLoserReleaseService} and swallows any {@link RuntimeException}
 * it raises, so a single failing tick never kills the scheduler thread.
 *
 * <p>Nothing is kept between ticks: each one selects the due release steps,
 * so after a restart the first tick resumes whatever was left pending.</p>
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled in test properties so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.auctions.loser-release.enabled", matchIfMissing = true)
public class AuctionLoserReleaseJob {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLoserReleaseJob.class);

    /** Service performing the dispatch sweep. */
    private final AuctionLoserReleaseService releaseService;

    /**
     * Builds the job with its dispatch collaborator.
     *
     * @param service service performing the dispatch sweep
     */
    public AuctionLoserReleaseJob(AuctionLoserReleaseService service) {
        this.releaseService = service;
    }

    /**
     * Runs one dispatch sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the next
     * tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.auctions.loser-release.interval-ms:30000}")
    public void dispatchLoserReleases() {
        try {
            releaseService.dispatchDueReleases();
        } catch (RuntimeException ex) {
            LOGGER.warn("Loser release tick failed: {}", ex.getMessage(), ex);
        }
    }
}

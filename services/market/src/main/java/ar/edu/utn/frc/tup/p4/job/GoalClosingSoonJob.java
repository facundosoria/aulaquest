package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalClosingSoonService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job periodically evaluating and publishing closing-soon
 * notification intents for open collective goals (US-9479 T03 / Task-9561).
 *
 * <p>Follows the same pattern as {@link ConfirmationDeadlineJob}: runs on a
 * fixed delay, guarded by {@code @ConditionalOnProperty(matchIfMissing = true)}
 * as a kill switch, and swallows any {@link RuntimeException} at {@code WARN}
 * level to avoid breaking the scheduler thread.</p>
 */
@Component
@ConditionalOnProperty(name = "market.goals.closing-soon.enabled", matchIfMissing = true)
public class GoalClosingSoonJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalClosingSoonJob.class);

    /**
     * Service performing the closing soon evaluation and intent publication.
     */
    private final GoalClosingSoonService goalClosingSoonService;

    /**
     * Builds the job with its closing soon service collaborator.
     *
     * @param service service performing closing soon evaluation
     */
    public GoalClosingSoonJob(GoalClosingSoonService service) {
        this.goalClosingSoonService = service;
    }

    /**
     * Runs one closing-soon evaluation sweep on a fixed delay. Any
     * {@link RuntimeException} raised by the service is logged at {@code WARN}
     * and swallowed: the next tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.goals.closing-soon.interval-ms:60000}")
    public void notifyClosingSoon() {
        try {
            goalClosingSoonService.notifyClosingSoon();
        } catch (RuntimeException ex) {
            LOGGER.warn("Goal closing soon tick failed: {}", ex.getMessage(), ex);
        }
    }
}

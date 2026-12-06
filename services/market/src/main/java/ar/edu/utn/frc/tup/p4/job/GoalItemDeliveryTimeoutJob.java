package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalItemDeliveryTimeoutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Goal item delivery deadline job (US-9474 T04). Thin scheduled entry point
 * mirroring {@link ConfirmationDeadlineJob}: it delegates to
 * {@link GoalItemDeliveryTimeoutService} and swallows any
 * {@link RuntimeException} it raises, so a single failing tick never kills
 * the scheduler thread.
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch: on in every profile, and disabled only in
 * {@code src/test/resources/application.properties}, so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.goals.item-credit-check-enabled", matchIfMissing = true)
public class GoalItemDeliveryTimeoutJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalItemDeliveryTimeoutJob.class);

    /**
     * Service performing the actual per-tick deadline sweep.
     */
    private final GoalItemDeliveryTimeoutService goalItemDeliveryTimeoutService;

    /**
     * Builds the job with its timeout service collaborator.
     *
     * @param service service performing the deadline sweep
     */
    public GoalItemDeliveryTimeoutJob(GoalItemDeliveryTimeoutService service) {
        this.goalItemDeliveryTimeoutService = service;
    }

    /**
     * Runs one deadline sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the
     * next tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.goals.item-credit-check-interval-ms:60000}")
    public void failOverdueDeliveries() {
        try {
            goalItemDeliveryTimeoutService.failOverdueDeliveries();
        } catch (RuntimeException ex) {
            LOGGER.warn("Goal item delivery deadline tick failed: {}", ex.getMessage(), ex);
        }
    }
}

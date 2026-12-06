package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalRecoveryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Goal closure job (US-9475 T01, Taiga task #9541, #9545). Scheduled entry
 * point mirroring {@link ConfirmationDeadlineJob} and
 * {@link HoldRequestTimeoutJob}: it delegates to {@link GoalClosureService}
 * and {@link GoalRecoveryService} and swallows any {@link RuntimeException}
 * they raise, so a single failing tick never kills the scheduler thread.
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled in test properties so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "market.goals.closure.enabled", matchIfMissing = true)
public class GoalClosureJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalClosureJob.class);

    /**
     * Service performing the goal closure sweep.
     */
    private final GoalClosureService goalClosureService;

    /**
     * Service performing the goal recovery sweep.
     */
    private final GoalRecoveryService goalRecoveryService;

    /**
     * Builds the job with its goal closure and recovery collaborators.
     *
     * @param closureService service performing the goal closure sweep
     * @param recoveryService service performing the recovery sweep
     */
    public GoalClosureJob(GoalClosureService closureService, GoalRecoveryService recoveryService) {
        this.goalClosureService = closureService;
        this.goalRecoveryService = recoveryService;
    }

    /**
     * Runs one goal closure and recovery sweep on a fixed delay. Any
     * {@link RuntimeException} raised by the services is logged at
     * {@code WARN} and swallowed: the next tick is the retry.
     */
    @Scheduled(fixedDelayString = "${market.goals.closure.interval-ms:30000}")
    public void closeOverdueGoals() {
        try {
            goalClosureService.closeOverdueGoals();
        } catch (RuntimeException ex) {
            LOGGER.warn("Goal closure tick failed: {}", ex.getMessage(), ex);
        }
        try {
            goalRecoveryService.recoverGoals();
        } catch (RuntimeException ex) {
            LOGGER.warn("Goal recovery tick failed: {}", ex.getMessage(), ex);
        }
    }
}

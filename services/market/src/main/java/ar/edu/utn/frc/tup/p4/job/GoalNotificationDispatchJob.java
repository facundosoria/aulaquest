package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.GoalNotificationDispatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job periodically dispatching pending collective goal notification
 * intents into the transactional outbox on {@code market.events}
 * (US-9479 T02 / Task-9560).
 *
 * <p>Mirrors the pattern of {@link ConfirmationDeadlineJob}: runs on a fixed
 * delay, guarded by {@code @ConditionalOnProperty(matchIfMissing = true)} as a
 * kill switch, and swallows any {@link RuntimeException} at {@code WARN}
 * level to avoid scheduler failure.</p>
 */
@Component
@ConditionalOnProperty(name = "market.goals.notifications.dispatch.enabled", matchIfMissing = true)
public class GoalNotificationDispatchJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalNotificationDispatchJob.class);

    /**
     * Service performing the batch notification dispatch.
     */
    private final GoalNotificationDispatchService dispatchService;

    /**
     * Builds the job with its dispatch service collaborator.
     *
     * @param service service performing the batch sweep
     */
    public GoalNotificationDispatchJob(GoalNotificationDispatchService service) {
        this.dispatchService = service;
    }

    /**
     * Runs one batch dispatch sweep on a fixed delay. Any {@link RuntimeException}
     * is logged at {@code WARN} and swallowed so the next tick retries.
     */
    @Scheduled(fixedDelayString = "${market.goals.notifications.dispatch.interval-ms:5000}")
    public void dispatchNotifications() {
        try {
            dispatchService.dispatchPendingNotifications();
        } catch (RuntimeException ex) {
            LOGGER.warn("Goal notification dispatch tick failed: {}", ex.getMessage(), ex);
        }
    }
}

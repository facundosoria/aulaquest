package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.ConfirmationDeadlineService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Confirmation deadline job (US-7697 T03, Propuesta C). Thin scheduled
 * entry point mirroring {@link BankHoldReconciliationJob}: it delegates to
 * {@link ConfirmationDeadlineService} and swallows any
 * {@link RuntimeException} it raises, so a single failing tick never kills
 * the scheduler thread.
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Saga C depends on this job, so it is on in every profile and
 * disabled only in {@code src/test/resources/application.properties}, so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "purchase.confirmation-deadline.enabled", matchIfMissing = true)
public class ConfirmationDeadlineJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfirmationDeadlineJob.class);

    /**
     * Service performing the actual per-tick deadline sweep.
     */
    private final ConfirmationDeadlineService confirmationDeadlineService;

    /**
     * Builds the job with its confirmation deadline service collaborator.
     *
     * @param service service performing the deadline sweep
     */
    public ConfirmationDeadlineJob(ConfirmationDeadlineService service) {
        this.confirmationDeadlineService = service;
    }

    /**
     * Runs one deadline sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the
     * next tick is the retry.
     */
    @Scheduled(fixedDelayString = "${purchase.confirmation-deadline.interval-ms:15000}")
    public void rollBackOverdueOrders() {
        try {
            confirmationDeadlineService.rollBackOverdueOrders();
        } catch (RuntimeException ex) {
            LOGGER.warn("Confirmation deadline tick failed: {}", ex.getMessage(), ex);
        }
    }
}

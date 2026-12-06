package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.HoldRequestTimeoutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hold request timeout job (US-10510). Thin scheduled entry point mirroring
 * {@link BankHoldReconciliationJob} and {@link ConfirmationDeadlineJob}: it
 * delegates to {@link HoldRequestTimeoutService} and swallows any
 * {@link RuntimeException} it raises, so a single failing tick never kills
 * the scheduler thread.
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch. Enabled by default; disabled explicitly in
 * {@code src/test/resources/application.properties} so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "purchase.hold-request-timeout.enabled", matchIfMissing = true)
public class HoldRequestTimeoutJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(HoldRequestTimeoutJob.class);

    /**
     * Service performing the actual per-tick timeout sweep.
     */
    private final HoldRequestTimeoutService holdRequestTimeoutService;

    /**
     * Builds the job with its hold request timeout service collaborator.
     *
     * @param service service performing the timeout sweep
     */
    public HoldRequestTimeoutJob(HoldRequestTimeoutService service) {
        this.holdRequestTimeoutService = service;
    }

    /**
     * Runs one timeout sweep on a fixed delay. Any {@link RuntimeException}
     * raised by the service is logged at {@code WARN} and swallowed: the
     * next tick is the retry.
     */
    @Scheduled(fixedDelayString = "${purchase.hold-request-timeout.interval-ms:30000}")
    public void expireTimedOutHoldRequests() {
        try {
            holdRequestTimeoutService.expireTimedOutHoldRequests();
        } catch (RuntimeException ex) {
            LOGGER.warn("Hold request timeout tick failed: {}", ex.getMessage(), ex);
        }
    }
}

package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.CreditRetryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Writes the due resends of {@code LIFE_PURCHASE_CONFIRMED} and
 * {@code ITEM_CONFIRMED} after Accounting answered {@code TECHNICAL_FAILURE}
 * (tpi-market#427). Thin scheduled entry point: it delegates to
 * {@link CreditRetryService} and swallows any {@link RuntimeException}, so a
 * failing tick never kills the scheduler thread.
 *
 * <p>{@code market.credit-retry.enabled} is the kill switch, on by default and
 * off in {@code src/test/resources/application.properties}, so no
 * {@code @SpringBootTest} picks up a live job.</p>
 */
@Component
@ConditionalOnProperty(name = "market.credit-retry.enabled", matchIfMissing = true)
public class CreditRetryJob {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CreditRetryJob.class);

    /** Service writing the due resends. */
    private final CreditRetryService creditRetryService;

    /**
     * Builds the job.
     *
     * @param service service writing the due resends
     */
    public CreditRetryJob(CreditRetryService service) {
        this.creditRetryService = service;
    }

    /**
     * Writes the due resends on a fixed delay (15 seconds by default).
     */
    @Scheduled(fixedDelayString = "${market.credit-retry.interval-ms:15000}")
    public void resendDue() {
        try {
            creditRetryService.resendDue();
        } catch (RuntimeException ex) {
            LOGGER.warn("Credit resend tick failed: {}", ex.getMessage(), ex);
        }
    }
}

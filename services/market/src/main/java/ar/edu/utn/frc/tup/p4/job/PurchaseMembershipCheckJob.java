package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.PurchaseMembershipCheckService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job for periodic sweeps of pending purchase membership checks
 * (Task #14242, GitHub #358 point 3.3). Thin scheduled entry point
 * delegating to {@link PurchaseMembershipCheckService#processPending()}
 * and swallowing any {@link RuntimeException} it raises so a single
 * failing tick never kills the scheduler thread.
 *
 * <p>Serves as the safety net for any missed after-commit triggers
 * (e.g. application restart, executor queue rejection, or transient
 * Cursos downtime).</p>
 */
@Component
@ConditionalOnProperty(name = "purchase.membership-check.enabled", matchIfMissing = true)
public class PurchaseMembershipCheckJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseMembershipCheckJob.class);

    /**
     * Service performing the membership revalidation and confirmation checks.
     */
    private final PurchaseMembershipCheckService purchaseMembershipCheckService;

    /**
     * Builds the job with its membership check service collaborator.
     *
     * @param service service performing the pending check sweep
     */
    public PurchaseMembershipCheckJob(PurchaseMembershipCheckService service) {
        this.purchaseMembershipCheckService = service;
    }

    /**
     * Runs one membership check sweep on a fixed delay. Any
     * {@link RuntimeException} raised by the service is logged at {@code WARN}
     * and swallowed: the next tick is the retry.
     */
    @Scheduled(fixedDelayString = "${purchase.membership-check.interval-ms:5000}")
    public void checkPendingOrders() {
        try {
            purchaseMembershipCheckService.processPending();
        } catch (RuntimeException ex) {
            LOGGER.warn("Purchase membership check tick failed: {}", ex.getMessage(), ex);
        }
    }
}

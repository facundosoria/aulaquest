package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.BankHoldReconciliationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reconciliation job (change 4, proposal §3 micro-architecture) — the
 * deferred {@code HOLD_GRANTED -> EXPIRED} TTL edge of the hold lifecycle.
 * Thin scheduled entry point mirroring {@link JwksRefreshJob}'s
 * {@code @Scheduled(fixedDelayString = ...)} shape: it delegates to
 * {@link BankHoldReconciliationService} and swallows any
 * {@link RuntimeException} it raises, so a single failing tick never kills
 * the scheduler thread.
 *
 * <p>{@code @ConditionalOnProperty(matchIfMissing = true)} is the kill
 * switch (design "Job toggle"): disabled explicitly in
 * {@code src/test/resources/application.properties} so no
 * {@code @SpringBootTest} picks up a live job during the test suite.</p>
 */
@Component
@ConditionalOnProperty(name = "bank-hold.reconciliation.enabled", matchIfMissing = true)
public class BankHoldReconciliationJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(BankHoldReconciliationJob.class);

    /**
     * Service performing the actual per-tick reconciliation sweep.
     */
    private final BankHoldReconciliationService reconciliationService;

    /**
     * Builds the job with its reconciliation service collaborator.
     *
     * @param service service performing the reconciliation sweep
     */
    public BankHoldReconciliationJob(BankHoldReconciliationService service) {
        this.reconciliationService = service;
    }

    /**
     * Runs one reconciliation sweep on a fixed delay. Any
     * {@link RuntimeException} raised by the service is logged at
     * {@code WARN} and swallowed: the next tick is the retry (proposal §2,
     * "retried next tick").
     */
    @Scheduled(fixedDelayString = "${bank-hold.reconciliation.interval-ms:60000}")
    public void reconcile() {
        try {
            reconciliationService.reconcileLapsedGrantedHolds();
        } catch (RuntimeException ex) {
            LOGGER.warn("Bank hold reconciliation tick failed: {}", ex.getMessage(), ex);
        }
    }
}

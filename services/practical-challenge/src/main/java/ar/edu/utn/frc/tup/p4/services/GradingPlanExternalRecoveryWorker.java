package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Periodically reconciles plan runs that wait for an external operation which already ended.
 *
 * <p>It is the restart and lost-callback recovery path of the component handoff: the ledger owns
 * the item and the run has no scan hint, so nothing else would ever look at it again. Each pass is
 * bounded and isolated per run, and it never dispatches a new provider call.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanExternalRecoveryWorker {

    /** Bounded reconciliation. */
    private final GradingPlanExternalRecovery recovery;
    /** Maximum runs inspected per pass. */
    private final int batch;
    /** Minimum age before an outstanding operation is inspected. */
    private final Duration grace;
    /** Maximum age of an outstanding operation before the run goes to review. */
    private final Duration window;

    /**
     * Creates the scheduled adapter.
     * @param externalRecovery reconcile service
     * @param batchSize maximum runs per pass
     * @param outstandingGrace minimum age before inspection
     * @param externalWindow maximum external age
     */
    public GradingPlanExternalRecoveryWorker(GradingPlanExternalRecovery externalRecovery,
            @Value("${app.grading-plan.external-recovery-batch:25}") int batchSize,
            @Value("${app.grading-plan.external-recovery-grace:2m}") Duration outstandingGrace,
            @Value("${app.grading-plan.external-recovery-window:30m}") Duration externalWindow) {
        recovery = externalRecovery;
        batch = batchSize;
        grace = outstandingGrace;
        window = externalWindow;
    }

    /** Runs one bounded pass; a failure is logged and retried on the next cadence. */
    @Scheduled(fixedDelayString = "${app.grading-plan.external-recovery-ms:60000}",
            initialDelayString = "${app.grading-plan.external-recovery-initial-delay-ms:45000}")
    public void reconcile() {
        try {
            int resolved = recovery.reconcile(batch, grace, window);
            if (resolved > 0) {
                log.info("GRADING_PLAN_EXTERNAL_RECOVERED resolved={}", resolved);
            }
        } catch (RuntimeException failure) {
            log.warn("GRADING_PLAN_EXTERNAL_RECOVERY_FAILED ({}: {})", failure.getClass().getSimpleName(),
                    failure.getMessage());
        }
    }
}

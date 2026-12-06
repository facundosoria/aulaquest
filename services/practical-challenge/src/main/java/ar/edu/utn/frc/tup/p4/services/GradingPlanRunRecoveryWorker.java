package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically allocates the durable run of a frozen plan delivery whose capture was lost.
 *
 * <p>The handoff that normally captures it only logs its failure, so this sweep is the recovery
 * path. It reuses the idempotent allocation and does nothing for attempts without a plan pin.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanRunRecoveryWorker {

    /** Smallest accepted bounded batch. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Bounded recovery scan. */
    private final GradingPlanRunRecovery recovery;
    /** Maximum attempts allocated per pass. */
    private final int batch;

    /**
     * Creates the scheduled adapter.
     * @param runRecovery idempotent allocation service
     * @param batchSize maximum attempts per pass
     */
    public GradingPlanRunRecoveryWorker(GradingPlanRunRecovery runRecovery,
            @Value("${app.grading-plan.recovery-batch:25}") int batchSize) {
        if (batchSize < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException("Plan run recovery batch size must be positive");
        }
        recovery = runRecovery;
        batch = batchSize;
    }

    /** Runs one bounded pass; a failure is logged and retried on the next cadence. */
    @Scheduled(fixedDelayString = "${app.grading-plan.recovery-ms:60000}",
            initialDelayString = "${app.grading-plan.recovery-initial-delay-ms:30000}")
    public void recover() {
        try {
            int allocated = recovery.reconcile(batch);
            if (allocated > 0) {
                log.info("GRADING_PLAN_RUNS_RECOVERED allocated={}", allocated);
            }
        } catch (RuntimeException failure) {
            log.warn("GRADING_PLAN_RUN_RECOVERY_FAILED ({})", failure.getClass().getSimpleName());
        }
    }
}

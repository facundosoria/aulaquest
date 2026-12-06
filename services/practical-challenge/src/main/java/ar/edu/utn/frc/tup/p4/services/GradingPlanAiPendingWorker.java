package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Periodically visits the AI criteria that wait in the background behind a provisional grade.
 *
 * <p>Each pass is bounded and isolated per item; a failure is logged and the next cadence tries again, and nothing
 * here ever contacts a provider directly: the next attempt is only prepared in the ledger.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanAiPendingWorker {

    /** Background retry logic. */
    private final GradingPlanAiPendingService pending;
    /** Maximum items visited per pass. */
    private final int batch;
    /** Shared time source. */
    private final Clock clock;

    /**
     * Creates the scheduled adapter.
     * @param service background retry logic
     * @param batchSize maximum items per pass
     * @param time shared time source
     */
    public GradingPlanAiPendingWorker(GradingPlanAiPendingService service,
            @Value("${app.grading-plan.ai-pending-batch:25}") int batchSize, Clock time) {
        pending = service;
        batch = batchSize;
        clock = time;
    }

    /** Runs one bounded pass. */
    @Scheduled(fixedDelayString = "${app.grading-plan.ai-pending-ms:60000}",
            initialDelayString = "${app.grading-plan.ai-pending-initial-delay-ms:60000}")
    public void visitDue() {
        try {
            int moved = pending.tick(clock.instant(), batch);
            if (moved > 0) {
                log.info("GRADING_PLAN_AI_PENDING_VISITED moved={}", moved);
            }
        } catch (RuntimeException failure) {
            log.warn("GRADING_PLAN_AI_PENDING_FAILED ({}: {})", failure.getClass().getSimpleName(),
                    failure.getMessage());
        }
    }
}

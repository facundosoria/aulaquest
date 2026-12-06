package ar.edu.utn.frc.tup.p4.attempts.worker;

import ar.edu.utn.frc.tup.p4.attempts.service.AutoEvaluationTimeoutSweep;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Schedules the automatic-correction timeout: it closes the theoretical attempts
 * whose automatic correction hung, which is what frees the life they hold.
 *
 * <p>It has its own flag, on by default, because it does not depend on the wider
 * correction-expiration policy.
 */
@Component
@ConditionalOnProperty(name = "app.correction.auto-evaluation.enabled",
        havingValue = "true", matchIfMissing = true)
public class AutoEvaluationTimeoutWorker {
    /** Timeout use case. */
    private final AutoEvaluationTimeoutSweep sweep;

    /**
     * Creates the scheduled adapter.
     * @param timeoutSweep automatic-correction timeout operation
     */
    public AutoEvaluationTimeoutWorker(AutoEvaluationTimeoutSweep timeoutSweep) {
        sweep = timeoutSweep;
    }

    /** Closes the attempts whose automatic correction never answered. */
    @Scheduled(fixedDelayString = "${app.correction.auto-evaluation.sweep-ms:60000}")
    public void runSweep() {
        sweep.expireOverdue();
    }
}

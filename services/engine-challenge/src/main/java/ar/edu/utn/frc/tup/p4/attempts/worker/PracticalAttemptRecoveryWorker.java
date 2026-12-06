package ar.edu.utn.frc.tup.p4.attempts.worker;

import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Schedules bounded recovery reads for practical attempts. */
@Component
@ConditionalOnProperty(prefix = "app.practical-challenge.reconciliation", name = "enabled", havingValue = "true")
public class PracticalAttemptRecoveryWorker {
    /** Practical recovery operation. */
    private final PracticalAttemptRecovery recovery;

    /** Creates the scheduled adapter.
     * @param practicalRecovery practical fact reconciliation operation
     */
    public PracticalAttemptRecoveryWorker(PracticalAttemptRecovery practicalRecovery) {
        recovery = practicalRecovery;
    }

    /** Runs one bounded practical recovery page. */
    @Scheduled(fixedDelayString = "${app.practical-challenge.reconciliation.interval-ms:60000}",
            initialDelayString = "${app.practical-challenge.reconciliation.initial-delay-ms:60000}",
            scheduler = "attemptRecoveryTaskScheduler")
    public void reconcile() {
        recovery.reconcile();
    }
}

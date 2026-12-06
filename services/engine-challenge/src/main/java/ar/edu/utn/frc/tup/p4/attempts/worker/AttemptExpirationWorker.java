package ar.edu.utn.frc.tup.p4.attempts.worker;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.SilentAiWaitExpiration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Schedules the selected runtime's practical correction-expiration sweep. */
@Component
@ConditionalOnProperty(name = "app.correction.expiration-enabled", havingValue = "true")
public class AttemptExpirationWorker {
    /** Expiration use case. */
    private final AttemptExpirationSweep expiration;
    /** Cap on a wait for a tutor result nobody announced. */
    private final SilentAiWaitExpiration silentAiWaits;

    /** Creates the scheduled adapter.
     * @param expirationSweep practical attempt expiration operation
     * @param silentWaits closes the waits for a tutor result nobody announced
     */
    public AttemptExpirationWorker(AttemptExpirationSweep expirationSweep, SilentAiWaitExpiration silentWaits) {
        expiration = expirationSweep;
        silentAiWaits = silentWaits;
    }

    /** Caps the silent AI waits, then runs the expiration sweep. */
    @Scheduled(fixedDelayString = "${app.correction.expiration-sweep-ms:300000}")
    public void runSweep() {
        try {
            silentAiWaits.expire();
        } finally {
            expiration.expireOverdueAttempts();
        }
    }
}

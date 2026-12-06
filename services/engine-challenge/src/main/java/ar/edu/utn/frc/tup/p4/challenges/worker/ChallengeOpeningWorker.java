package ar.edu.utn.frc.tup.p4.challenges.worker;

import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeOpeningSweep;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Schedules the reconciliation of drafts whose content is already available. */
@Component
@ConditionalOnProperty(prefix = "app.challenge.opening", name = "enabled", havingValue = "true")
public class ChallengeOpeningWorker {
    /** Publication sweep. */
    private final ChallengeOpeningSweep sweep;

    /** Creates the scheduled adapter.
     * @param openingSweep publication sweep
     */
    public ChallengeOpeningWorker(ChallengeOpeningSweep openingSweep) {
        sweep = openingSweep;
    }

    /** Runs one publication sweep. */
    @Scheduled(fixedDelayString = "${app.challenge.opening.interval-ms:60000}",
            initialDelayString = "${app.challenge.opening.initial-delay-ms:30000}")
    public void run() {
        sweep.publishDue();
    }
}

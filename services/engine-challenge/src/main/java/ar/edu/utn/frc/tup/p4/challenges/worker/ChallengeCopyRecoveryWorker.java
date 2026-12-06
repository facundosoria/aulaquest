package ar.edu.utn.frc.tup.p4.challenges.worker;

import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Schedules bounded recovery pages for pending copy-to-cohort operations. */
@Component
@ConditionalOnProperty(prefix = "app.challenge-copy", name = "enabled", havingValue = "true")
public class ChallengeCopyRecoveryWorker {
    /** Copy recovery operation. */
    private final ChallengeCopyService copies;

    /** Creates the scheduled adapter.
     * @param copyService copy recovery operation
     */
    public ChallengeCopyRecoveryWorker(ChallengeCopyService copyService) {
        copies = copyService;
    }

    /** Runs one bounded copy recovery page. */
    @Scheduled(fixedDelayString = "${app.challenge-copy.interval-ms:30000}",
            initialDelayString = "${app.challenge-copy.initial-delay-ms:30000}")
    public void recover() {
        copies.recoverDue();
    }
}

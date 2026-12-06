package ar.edu.utn.frc.tup.p4.attempts.worker;

import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningSweep;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Schedules durable provisioning independently of correction and expiration jobs. */
@Component
public class PracticalProvisioningWorker {
    /** Bounded continuation sweep. */
    private final PracticalProvisioningSweep sweep;

    /** Creates the scheduled adapter.
     * @param provisioningSweep pending practical opening sweep
     */
    public PracticalProvisioningWorker(PracticalProvisioningSweep provisioningSweep) {
        sweep = provisioningSweep;
    }

    /** Drains existing work regardless of the flag for new openings. */
    @Scheduled(scheduler = "practicalProvisioningTaskScheduler",
            fixedDelayString = "${app.attempts.async-provisioning.interval-ms:2500}",
            initialDelayString = "${app.attempts.async-provisioning.initial-delay-ms:2500}")
    public void reconcile() {
        sweep.reconcile();
    }
}

package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Safety net of the provisioning: finds the challenges still PROVISIONING whose
 * lease is absent or expired — the application restarted, an executor queue was
 * full, a lease expired, a backoff elapsed — and hands them to the executor. It
 * runs on a scheduler of its own, never the default single-thread one, so a slow
 * sweep cannot delay another scheduled task. The claim itself happens in the
 * job, so a row handed over twice, or by two instances, is provisioned once.
 */
@Component
@RequiredArgsConstructor
public class ChallengeProvisioningSweeper {

    /** Sweeper logger. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengeProvisioningSweeper.class);

    /** Challenge repository, source of the due rows. */
    private final PracticalChallengeJpaRepository repository;

    /** Hands the due rows to the executor. */
    private final ChallengeProvisioningDispatcher dispatcher;

    /** Provisioning configuration, source of the batch size. */
    private final ChallengeProvisioningProperties properties;

    /** Time source, compared with the leases. */
    private final Clock clock;

    /**
     * Looks for rows nobody holds a lease on and hands them over. It never
     * throws: a failed sweep is logged and the next one tries again.
     * @return how many challenges were handed to the executor
     */
    @Scheduled(initialDelayString = "${app.challenges.provisioning.sweeper-interval:15s}",
            fixedDelayString = "${app.challenges.provisioning.sweeper-interval:15s}",
            scheduler = ChallengeProvisioningConfiguration.SWEEPER_SCHEDULER)
    public int sweep() {
        try {
            Instant now = clock.instant();
            int maxAttempts = Math.max(1, properties.getMaxAttempts());
            // A job that died hard after its last claim would otherwise be claimed forever
            // or never finished.
            int exhausted = repository.failExhausted(ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED,
                    maxAttempts, PracticalErrorCode.INTERNAL_ERROR.code(), now);
            if (exhausted > 0) {
                LOG.warn("Challenge provisioning sweep: {} row(s) used their whole attempt budget and were failed",
                        exhausted);
            }
            List<String> due = repository.findDueForProvisioning(ProvisioningStatus.PROVISIONING, now, maxAttempts,
                    PageRequest.of(0, Math.max(1, properties.getSweeperBatchSize())));
            int handedOver = 0;
            for (String challengeId : due) {
                if (!dispatcher.submit(challengeId)) {
                    break;
                }
                handedOver++;
            }
            if (!due.isEmpty()) {
                LOG.info("Provisioning sweep: {} due, {} handed to the executor", due.size(), handedOver);
            }
            return handedOver;
        } catch (RuntimeException failure) {
            LOG.error("The provisioning sweep failed; it will run again", failure);
            return 0;
        }
    }
}

package ar.edu.utn.frc.tup.p4.community.challenges.services;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Recovers late completions without depending on a student opening the community. */
@Component
@ConditionalOnProperty(name = "app.challenges.release-notifications.enabled", havingValue = "true", matchIfMissing = true)
public class ChallengeReleaseNotificationJob {

    /** Transactional delivery reconciliation. */
    private final ChallengeReleaseRecorder recorder;

    /**
     * Creates the periodic reconciliation.
     * @param pRecorder transactional release notices
     */
    public ChallengeReleaseNotificationJob(final ChallengeReleaseRecorder pRecorder) {
        this.recorder = pRecorder;
    }

    /** Retries missing notices; durable claims prevent duplicates across instances. */
    @Scheduled(fixedDelayString = "${app.challenges.release-notifications.fixed-delay:60000}")
    public void reconcile() {
        recorder.reconcile();
    }
}

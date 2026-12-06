package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.services.invitation.InvitationRetryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Looks, at a fixed delay, for invitation batches the users service never
 * confirmed and publishes them again. Requires @EnableScheduling. The work is
 * claimed in the database, so several instances never repeat a batch.
 */
@Component
public class InvitationRetryJob {

    /** Records a run that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(InvitationRetryJob.class);

    /** Retry rules. */
    private final InvitationRetryService retryService;

    /**
     * Creates the job.
     * @param service retry rules
     */
    public InvitationRetryJob(InvitationRetryService service) {
        this.retryService = service;
    }

    /** Runs one pass; a failure is logged so the next pass still happens. */
    @Scheduled(fixedDelayString = "${app.invitations.retry-interval-ms:60000}",
            initialDelayString = "${app.invitations.retry-interval-ms:60000}")
    public void run() {
        try {
            retryService.retryStalled(Instant.now());
        } catch (RuntimeException exception) {
            LOG.error("The invitation retry job failed; it will run again", exception);
        }
    }
}

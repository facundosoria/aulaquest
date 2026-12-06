package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationAlertService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Once a day, tells the professors about students who were invited days ago
 * and still have not finished. Requires @EnableScheduling. Off by default:
 * Notifications needs the template and Users has to return the email of the
 * professor before the mail can go out.
 */
@Component
public class InvitationAlertJob {

    /** Records a run that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(InvitationAlertJob.class);

    /** Alert rules. */
    private final InvitationAlertService alertService;

    /** Tells whether the alert is switched on. */
    private final InvitationProperties properties;

    /**
     * Creates the job.
     * @param service alert rules
     * @param invitationProperties invitation settings
     */
    public InvitationAlertJob(InvitationAlertService service, InvitationProperties invitationProperties) {
        this.alertService = service;
        this.properties = invitationProperties;
    }

    /** Runs one pass; a failure is logged so the next day still runs. */
    @Scheduled(cron = "${app.invitations.alert-cron:0 0 9 * * *}")
    public void run() {
        if (!properties.isAlertEnabled()) {
            return;
        }
        try {
            alertService.alertUnfinished(Instant.now());
        } catch (RuntimeException exception) {
            LOG.error("The invitation alert job failed; it will run again", exception);
        }
    }
}

package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Publishes again the batches the users service never answered. Courses has no
 * outbox: the status of the entries is the queue, so an entry that is still
 * PENDING_SEND after the waiting time was not confirmed. The same batch goes
 * out with the same event id, so the users service never issues two links. An
 * entry that exhausts its attempts is given up as FAILED and shows in the panel.
 */
@Service
public class InvitationRetryService {

    /** Reason shown in the panel for an entry that could never be published. */
    public static final String NOT_PUBLISHED_REASON = "No se pudo publicar la invitación";

    /** Records the batches that are published again. */
    private static final Logger LOG = LoggerFactory.getLogger(InvitationRetryService.class);

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Carries each batch request to the after-commit dispatcher. */
    private final ApplicationEventPublisher events;

    /** Waiting time and attempt limit. */
    private final InvitationProperties properties;

    /**
     * Creates the retry service.
     * @param rosters roster persistence access
     * @param applicationEvents Spring application event publisher
     * @param invitationProperties invitation settings
     */
    public InvitationRetryService(StudentRosterRepository rosters, ApplicationEventPublisher applicationEvents,
                                  InvitationProperties invitationProperties) {
        this.rosterRepository = rosters;
        this.events = applicationEvents;
        this.properties = invitationProperties;
    }

    /**
     * Gives up the entries out of attempts and publishes the stalled batches again.
     * @param now moment the job runs
     * @return number of entries whose batch was published again
     */
    @Transactional
    public int retryStalled(Instant now) {
        Instant moment = now.truncatedTo(ChronoUnit.MICROS);
        Instant threshold = moment.minus(Duration.ofMinutes(properties.getRetryAfterMinutes()));
        int maxAttempts = properties.getMaxSendAttempts();

        int givenUp = rosterRepository.failExhausted(NOT_PUBLISHED_REASON, moment, threshold, maxAttempts);
        if (givenUp > 0) {
            LOG.error("{} invitations were given up after {} attempts without an answer",
                    givenUp, maxAttempts);
        }
        int republished = 0;
        for (UUID batchId : rosterRepository.findStalledBatchIds(InvitationStatus.PENDING_SEND, threshold)) {
            republished += republish(batchId, moment, threshold, maxAttempts);
        }
        return republished;
    }

    private int republish(UUID batchId, Instant moment, Instant threshold, int maxAttempts) {
        int claimed = rosterRepository.claimBatchForRetry(batchId, moment, threshold, maxAttempts);
        if (claimed == 0) {
            return 0;
        }
        List<StudentRoster> rows = rosterRepository
                .findByLastBatchIdAndInvitationStatusAndLastAttemptAtAndActiveTrue(
                        batchId, InvitationStatus.PENDING_SEND, moment);
        if (rows.isEmpty()) {
            return 0;
        }
        CourseCohort cohort = rows.get(0).getCourseCohort();
        LOG.warn("Publishing batch {} again: {} entries were not confirmed", batchId, rows.size());
        events.publishEvent(InvitationRequests.create(cohort, batchId, rows.get(0).isLastBatchResend(), rows));
        return rows.size();
    }
}

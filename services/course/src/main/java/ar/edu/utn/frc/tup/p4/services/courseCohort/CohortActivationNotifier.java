package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortActivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortDeactivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationService;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * What the rest of the platform is told when a Course Cohort becomes ACTIVE:
 * the activation event for the other services, and the invitations to every
 * email of the roster. Both are one consequence of the activation, so they
 * travel together. A deactivation is told here too: the rest of the platform
 * gets COURSE_COHORT_DEACTIVATED and IA governance drops a pending
 * calibration alert.
 */
@Component
public class CohortActivationNotifier {

    /** Publishes integration events owned by the Courses domain. */
    private final OutboxEventPublisher eventPublisher;

    /** Invites the roster of the cohort. */
    private final InvitationService invitationService;

    /** Tells IA governance that a cohort with a pending calibration alert is gone. */
    private final CalibrationDueNotifier calibrationDue;

    /** Who the Notifications bell addresses the activation to. */
    private final CohortNoticeRecipients noticeRecipients;

    /**
     * Creates the notifier.
     * @param kafkaEventPublisher Courses domain integration event publisher
     * @param invitations invites the roster when a cohort is activated
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     * @param recipients resolves who the activation notice is for
     */
    public CohortActivationNotifier(OutboxEventPublisher kafkaEventPublisher, InvitationService invitations,
                                    CalibrationDueNotifier calibrationDueNotifier,
                                    CohortNoticeRecipients recipients) {
        this.eventPublisher = kafkaEventPublisher;
        this.invitationService = invitations;
        this.calibrationDue = calibrationDueNotifier;
        this.noticeRecipients = recipients;
    }

    /**
     * Announces the activation and invites the roster. Meant to run inside the
     * transaction that activates the cohort, so the invitations are marked
     * together with the activation and published only if it commits.
     * @param cohort cohort that was just activated, with its course loaded
     */
    public void activated(CourseCohort cohort) {
        activated(cohort, null);
    }

    /**
     * Announces the activation and invites the roster,
     * tagging the actor who performed it.
     * @param cohort cohort that was just activated, with its course loaded
     * @param actorId identifier of user who activated the cohort
     */
    public void activated(CourseCohort cohort, UUID actorId) {
        CourseCohortActivated payload = new CourseCohortActivated(
                cohort.getId(),
                cohort.getCourseBase().getId(),
                cohort.getCourseBase().getInstitution().getId(),
                cohort.getStartDate(),
                cohort.getEndDate(),
                actorId,
                noticeRecipients.staff(cohort.getId(), actorId));
        EventEnvelope<CourseCohortActivated> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.COURSE_COHORT_ACTIVATED,
                CourseEventTypes.COURSE_COHORT_ACTIVATED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        eventPublisher.publish(CourseEventMessageKeys.forCohort(cohort.getId()), event);
        invitationService.inviteNotInvited(cohort.getId());
    }

    /**
     * Announces a deactivated cohort on courses.events and tells IA governance
     * if it had a pending calibration alert. Meant to run inside the
     * deactivation transaction, so the outbox only sends it if it commits.
     * @param cohort cohort that was just deactivated
     */
    public void deactivated(CourseCohort cohort) {
        CourseCohortDeactivated payload = new CourseCohortDeactivated(
                cohort.getId(),
                cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null,
                cohort.getLastUpdatedUser(),
                Instant.now());
        EventEnvelope<CourseCohortDeactivated> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.COURSE_COHORT_DEACTIVATED,
                CourseEventTypes.COURSE_COHORT_DEACTIVATED_VERSION,
                payload.deactivatedAt(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        eventPublisher.publish(CourseEventMessageKeys.forCohort(cohort.getId()), event);
        calibrationDue.notifyDeactivated(cohort);
    }
}

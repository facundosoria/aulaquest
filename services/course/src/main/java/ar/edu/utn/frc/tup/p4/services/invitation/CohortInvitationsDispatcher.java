package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CohortInvitationsRequested;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Sends COHORT_INVITATIONS_REQUESTED to Kafka once the entries were committed
 * as PENDING_SEND. The event id comes from the batch, so publishing the same
 * batch again, by a retry or by the job, is the same event for the users
 * service. A send that still fails is only logged: the entries are still
 * PENDING_SEND and the retry job publishes the batch again.
 */
@Component
public class CohortInvitationsDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public CohortInvitationsDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the batch after the commit, off the request thread.
     * @param request batch of emails to invite
     */
    @EventListener
    public void dispatch(CohortInvitationsRequested request) {
        EventEnvelope<CohortInvitationsRequested> event = new EventEnvelope<>(
                InvitationRequests.eventId(request.batchId()),
                CourseEventTypes.COHORT_INVITATIONS_REQUESTED,
                CourseEventTypes.COHORT_INVITATIONS_REQUESTED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                request);
        String messageKey = CourseEventMessageKeys.forCohort(request.courseCohortId());

        eventPublisher.publish(messageKey, event);
    }
}

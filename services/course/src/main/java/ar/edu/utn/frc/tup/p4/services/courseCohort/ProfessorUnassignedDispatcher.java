package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorUnassigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Sends PROFESSOR_UNASSIGNED once the withdrawal transaction commits. */
@Component
public class ProfessorUnassignedDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public ProfessorUnassignedDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the withdrawal after commit, keyed by cohort so it stays
     * ordered after the assignment of the same professor.
     * @param payload professor unassignment to announce
     */
    @EventListener
    public void dispatch(ProfessorUnassigned payload) {
        EventEnvelope<ProfessorUnassigned> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.PROFESSOR_UNASSIGNED,
                CourseEventTypes.PROFESSOR_UNASSIGNED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forCohort(payload.courseCohortId());

        eventPublisher.publish(messageKey, event);
    }
}

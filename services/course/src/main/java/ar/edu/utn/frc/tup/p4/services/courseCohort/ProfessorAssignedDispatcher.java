package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Sends PROFESSOR_ASSIGNED after the cohort transaction commits. */
@Component
public class ProfessorAssignedDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public ProfessorAssignedDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes one event per assigned professor after commit.
     * @param payload professor assignment to announce
     */
    @EventListener
    public void dispatch(ProfessorAssigned payload) {
        EventEnvelope<ProfessorAssigned> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.PROFESSOR_ASSIGNED,
                CourseEventTypes.PROFESSOR_ASSIGNED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forCohort(payload.courseCohortId());
        eventPublisher.publish(messageKey, event);
    }
}

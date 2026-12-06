package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentGroupChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Sends STUDENT_GROUP_CHANGED once the group replacement transaction commits. */
@Component
public class StudentGroupChangedDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public StudentGroupChangedDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the group change after commit without failing the saved move.
     * @param payload group change to announce
     */
    @EventListener
    public void dispatch(StudentGroupChanged payload) {
        EventEnvelope<StudentGroupChanged> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.STUDENT_GROUP_CHANGED,
                CourseEventTypes.STUDENT_GROUP_CHANGED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forEnrollment(payload.enrollmentId());

        eventPublisher.publish(messageKey, event);
    }
}

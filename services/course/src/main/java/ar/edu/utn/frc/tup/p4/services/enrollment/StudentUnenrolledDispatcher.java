package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentUnenrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Sends an audited STUDENT_UNENROLLED event once its transaction commits. */
@Component
public class StudentUnenrolledDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public StudentUnenrolledDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the persisted withdrawal after commit, preserving enrollment
     * order and leaving the completed withdrawal unaffected by broker errors.
     * @param payload audited withdrawal to announce
     */
    @EventListener
    public void dispatch(StudentUnenrolled payload) {
        EventEnvelope<StudentUnenrolled> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.STUDENT_UNENROLLED,
                CourseEventTypes.STUDENT_UNENROLLED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forEnrollment(payload.enrollmentId());

        eventPublisher.publish(messageKey, event);
    }
}

package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends STUDENT_ENROLLED to Kafka once the Enrollment is committed. Sending
 * inside the transaction risked announcing a student whose Enrollment was
 * later rolled back, and users would have activated an account backed by
 * nothing. A send that still fails after its retries is logged: the student
 * stays blocked until users redelivers the registration, which republishes the
 * event.
 */
@Component
public class StudentEnrolledDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public StudentEnrolledDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the payload after the commit, off the request thread: a broker
     * that does not answer must not turn a saved approval into a 503. A failed
     * send is retried with the same envelope, so a consumer that did receive an
     * attempt it never acknowledged can drop the duplicate by eventId.
     * fallbackExecution keeps it working outside a transaction.
     * @param payload validated Enrollment announced to the users service
     */
    @EventListener
    public void dispatch(StudentEnrolled payload) {
        EventEnvelope<StudentEnrolled> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.STUDENT_ENROLLED,
                CourseEventTypes.STUDENT_ENROLLED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forEnrollment(payload.enrollmentId());

        eventPublisher.publish(messageKey, event);
    }
}

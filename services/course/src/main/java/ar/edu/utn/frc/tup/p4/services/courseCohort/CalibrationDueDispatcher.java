package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortCalibrationDue;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Sends COURSE_COHORT_CALIBRATION_DUE once the cohort change commits. */
@Component
public class CalibrationDueDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public CalibrationDueDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the calibration due snapshot after commit, never failing the change.
     * @param payload snapshot to announce
     */
    @EventListener
    public void dispatch(CourseCohortCalibrationDue payload) {
        EventEnvelope<CourseCohortCalibrationDue> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.COURSE_COHORT_CALIBRATION_DUE,
                CourseEventTypes.COURSE_COHORT_CALIBRATION_DUE_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forCohort(payload.courseCohortId());

        eventPublisher.publish(messageKey, event);
    }
}

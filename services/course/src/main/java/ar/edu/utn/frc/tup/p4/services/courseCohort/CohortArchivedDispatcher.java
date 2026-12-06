package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortArchived;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends COURSE_COHORT_ARCHIVED once the archive commits, so Motor de Desafios
 * never closes the attempts of a cohort whose archive was rolled back.
 */
@Component
public class CohortArchivedDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public CohortArchivedDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes the archive after commit, keyed by cohort so it stays ordered
     * after the activation of the same cohort.
     * @param payload archived cohort to announce
     */
    @EventListener
    public void dispatch(CourseCohortArchived payload) {
        EventEnvelope<CourseCohortArchived> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.COURSE_COHORT_ARCHIVED,
                CourseEventTypes.COURSE_COHORT_ARCHIVED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forCohort(payload.courseCohortId());

        eventPublisher.publish(messageKey, event);
    }
}

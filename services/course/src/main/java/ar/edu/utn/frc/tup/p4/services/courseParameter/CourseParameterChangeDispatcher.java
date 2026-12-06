package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseParametersChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Publishes cohort parameter invalidations only after their write transaction
 * commits.
 */
@Component
public class CourseParameterChangeDispatcher {

    /** Sends the envelope to the Courses topic. */
    private final OutboxEventPublisher publisher;

    /**
     * @param eventPublisher Courses event publisher
     */
    public CourseParameterChangeDispatcher(OutboxEventPublisher eventPublisher) {
        this.publisher = eventPublisher;
    }

    /**
     * Sends the invalidation keyed by cohort.
     *
     * @param payload parameters that changed
     */
    @EventListener
    public void dispatch(CourseParametersChanged payload) {
        EventEnvelope<CourseParametersChanged> event = new EventEnvelope<>(UUID.randomUUID(),
                CourseEventTypes.COURSE_PARAMETERS_CHANGED,
                CourseEventTypes.COURSE_PARAMETERS_CHANGED_VERSION, Instant.now(),
                CourseEventTypes.EVENT_PRODUCER, payload);
        publisher.publish(CourseEventMessageKeys.forCohort(payload.courseCohortId()), event);
    }
}

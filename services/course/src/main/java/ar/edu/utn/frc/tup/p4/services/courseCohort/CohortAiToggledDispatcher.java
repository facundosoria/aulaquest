package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortAiToggled;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends COURSE_COHORT_AI_TOGGLED once the cohort's AI enabled status changes,
 * so consumers like llm-service can invalidate cached AI status.
 */
@Component
public class CohortAiToggledDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * Creates the dispatcher.
     * @param publisher Courses domain integration event publisher
     */
    public CohortAiToggledDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Publishes COURSE_COHORT_AI_TOGGLED keyed by cohort.
     * @param payload AI toggled event payload to announce
     */
    @EventListener
    public void dispatch(CourseCohortAiToggled payload) {
        if (payload == null) {
            return;
        }
        Instant timestamp = payload.changedAt() != null ? payload.changedAt() : Instant.now();
        EventEnvelope<CourseCohortAiToggled> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.COURSE_COHORT_AI_TOGGLED,
                CourseEventTypes.COURSE_COHORT_AI_TOGGLED_VERSION,
                timestamp,
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forCohort(payload.courseCohortId());

        eventPublisher.publish(messageKey, event);
    }
}

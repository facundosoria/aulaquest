package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Sends the material events to courses.events, keyed by cohort to keep order. */
@Component
public class CourseMaterialDispatcher {

    /** Infrastructure adapter that sends the envelope to the domain topic. */
    private final OutboxEventPublisher eventPublisher;

    /**
     * @param publisher Courses domain integration event publisher
     */
    public CourseMaterialDispatcher(OutboxEventPublisher publisher) {
        this.eventPublisher = publisher;
    }

    /**
     * Announces a verified file.
     *
     * @param payload what llm-service needs to read and index it
     */
    @EventListener
    public void published(CourseMaterialPublished payload) {
        send(CourseEventTypes.COURSE_MATERIAL_PUBLISHED, payload.courseCohortId(), payload);
    }

    /**
     * Announces that a file is gone.
     *
     * @param payload which material to forget
     */
    @EventListener
    public void retired(CourseMaterialRetired payload) {
        send(CourseEventTypes.COURSE_MATERIAL_RETIRED, payload.courseCohortId(), payload);
    }

    /**
     * Announces that a section's availability window changed.
     *
     * @param payload section availability details
     */
    @EventListener
    public void availabilityChanged(CourseSectionAvailabilityChanged payload) {
        send(CourseEventTypes.COURSE_SECTION_AVAILABILITY_CHANGED, payload.courseCohortId(), payload);
    }

    /**
     * Replaces an announced version by a new one. The replacement is announced
     * only when the retirement reached the broker: otherwise llm-service could
     * keep the old version active and leave the new one waiting for activation.
     *
     * @param replacement the version to retire and the one that replaces it
     */
    @EventListener
    public void replaced(CourseMaterialReplacement replacement) {
        CourseMaterialRetired retired = replacement.retired();
        if (retired != null) {
            send(CourseEventTypes.COURSE_MATERIAL_RETIRED, retired.courseCohortId(), retired);
        }
        CourseMaterialPublished published = replacement.published();
        if (published != null) {
            send(CourseEventTypes.COURSE_MATERIAL_PUBLISHED, published.courseCohortId(),
                    published);
        }
    }

    private boolean send(String type, UUID courseCohortId, Object payload) {
        EventEnvelope<Object> event = new EventEnvelope<>(UUID.randomUUID(), type,
                CourseEventTypes.COURSE_MATERIAL_VERSION, Instant.now(), CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forCohort(courseCohortId);
        eventPublisher.publish(messageKey, event);
        return true;
    }
}

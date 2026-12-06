package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortAiToggled;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Publishes {@link CourseCohortAiToggled} when a cohort's AI enabled
 * flag actually changes.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class CohortAiToggledNotifier {

    /** Carries the payload to {@link CohortAiToggledDispatcher}. */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * Creates the notifier.
     * @param events Spring application event publisher
     */
    public CohortAiToggledNotifier(ApplicationEventPublisher events) {
        this.applicationEvents = events;
    }

    /**
     * Publishes {@link CourseCohortAiToggled} only if AI enabled changed.
     *
     * @param cohort current cohort state
     * @param previousAiEnabled whether AI was enabled before the change
     */
    public void notifyIfChanged(CourseCohort cohort, boolean previousAiEnabled) {
        if (cohort == null || previousAiEnabled == cohort.isAiEnabled()) {
            return;
        }
        applicationEvents.publishEvent(new CourseCohortAiToggled(
                cohort.getId(),
                cohort.isAiEnabled(),
                Instant.now()));
    }
}

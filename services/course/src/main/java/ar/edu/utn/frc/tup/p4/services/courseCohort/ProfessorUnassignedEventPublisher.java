package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Backwards-compatible alias for {@link CourseCohortProfessorEventPublisher}.
 *
 * @deprecated Use {@link CourseCohortProfessorEventPublisher} instead.
 */
@Deprecated
@Service
public class ProfessorUnassignedEventPublisher extends CourseCohortProfessorEventPublisher {

    /**
     * Creates the publisher.
     * @param events Spring application event publisher
     */
    public ProfessorUnassignedEventPublisher(ApplicationEventPublisher events) {
        super(events);
    }
}

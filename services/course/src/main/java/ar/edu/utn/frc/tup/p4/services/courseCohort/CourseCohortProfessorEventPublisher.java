package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorUnassigned;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Builds professor assignment and unassignment event payloads
 * and hands them to the after-commit dispatcher.
 */
@Service
public class CourseCohortProfessorEventPublisher {

    /** Carries the payload to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * Creates the publisher.
     * @param events Spring application event publisher
     */
    public CourseCohortProfessorEventPublisher(ApplicationEventPublisher events) {
        this.applicationEvents = events;
    }

    /**
     * Announces that a professor assignment was withdrawn from a cohort.
     * @param cohort cohort the professor leaves
     * @param professorId professor that is no longer assigned
     * @param actorUserId user who withdrew the assignment, or null
     */
    public void professorUnassigned(CourseCohort cohort, UUID professorId, UUID actorUserId) {
        UUID courseBaseId = cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null;
        applicationEvents.publishEvent(new ProfessorUnassigned(
                cohort.getId(),
                courseBaseId,
                professorId,
                actorUserId,
                Instant.now()));
    }

    /**
     * Announces a persisted assignment after commit.
     * @param cohort cohort where the professor is assigned
     * @param assignment entity describing the assignment and role
     * @param actorUserId user who made the assignment, or null
     */
    public void professorAssigned(CourseCohort cohort, CourseCohortProfessor assignment,
                                  UUID actorUserId) {
        UUID courseBaseId = cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null;
        applicationEvents.publishEvent(new ProfessorAssigned(
                cohort.getId(), courseBaseId, assignment.getProfessorId(),
                assignment.getRole() != null ? assignment.getRole().name() : null,
                actorUserId, Instant.now()));
    }
}

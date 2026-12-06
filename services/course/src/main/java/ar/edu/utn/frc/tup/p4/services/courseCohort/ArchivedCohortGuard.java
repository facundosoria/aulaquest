package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * An ARCHIVED cohort is read-only (US-06, CA6): its academic data can still be
 * read, but no ordinary change is accepted anymore.
 */
@Component
public class ArchivedCohortGuard {

    /** Message of the 409 returned when changing an archived cohort. */
    public static final String READ_ONLY_MESSAGE = "An archived Course Cohort is read-only";

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /**
     * Creates the guard.
     *
     * @param cohorts persistence for Course Cohorts
     */
    public ArchivedCohortGuard(CourseCohortRepository cohorts) {
        this.courseCohortRepository = cohorts;
    }

    /**
     * Rejects a change on the cohort with 409 when it is archived.
     *
     * @param courseCohortId Course Cohort identifier
     */
    public void assertNotArchived(UUID courseCohortId) {
        if (courseCohortRepository.existsByIdAndStatus(courseCohortId, CohortStatus.ARCHIVED)) {
            throw readOnly();
        }
    }

    /**
     * Rejects a change on the cohort with 409 when it is archived.
     *
     * @param cohorts persistence for Course Cohorts
     * @param courseCohortId Course Cohort identifier
     */
    public static void assertNotArchived(CourseCohortRepository cohorts, UUID courseCohortId) {
        if (cohorts.existsByIdAndStatus(courseCohortId, CohortStatus.ARCHIVED)) {
            throw readOnly();
        }
    }

    /**
     * Rejects a change on an already loaded cohort with 409 when it is archived.
     *
     * @param cohort loaded Course Cohort
     */
    public static void assertNotArchived(CourseCohort cohort) {
        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw readOnly();
        }
    }

    /**
     * Builds the rejection for changes on an archived cohort.
     *
     * @return 409 CourseException with COURSE_COHORT_ARCHIVED
     */
    public static ResponseStatusException readOnly() {
        return new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_ARCHIVED, READ_ONLY_MESSAGE);
    }
}

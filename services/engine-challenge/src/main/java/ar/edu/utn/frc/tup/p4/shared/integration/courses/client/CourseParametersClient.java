package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import java.util.UUID;

/** Port used by the engine to read COURSE parameters from Courses. */
public interface CourseParametersClient {

    /**
     * Reads the global COURSE defaults.
     *
     * @return validated global snapshot
     */
    CourseParameters fetch();

    /**
     * Reads the six effective COURSE parameters of one cohort.
     *
     * @param courseCohortId cohort identifier
     * @param organizationId organization that owns the cohort
     * @return validated cohort snapshot
     */
    CourseParameters fetchForCourse(UUID courseCohortId, UUID organizationId);
}

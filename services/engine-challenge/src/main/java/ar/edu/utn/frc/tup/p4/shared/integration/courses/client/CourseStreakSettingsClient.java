package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import java.util.UUID;

/** Port for reading the daily goal and streak settings of a course cohort. */
public interface CourseStreakSettingsClient {

    /**
     * Reads and validates the streak settings configured for a course cohort.
     *
     * @param courseCohortId course cohort identifier
     * @param organizationId organization that owns the course cohort
     * @return validated streak settings
     */
    StreakSettings fetch(UUID courseCohortId, UUID organizationId);
}

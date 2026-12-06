package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.mappers.WireKeys;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import ar.edu.utn.frc.tup.p4.services.NameKeys;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Rules for the display name of a Course Cohort: it is unique among every
 * active cohort, whatever its Course Base or status, compared through
 * {@link NameKeys}. Archived cohorts count, since names carry their year
 * (INGLES-2024) and reusing one would make the history ambiguous.
 */
public final class CohortDisplayNameRules {

    /** Error message when another cohort already uses the display name. */
    public static final String DUPLICATE_MESSAGE = "A Course Cohort with this name already exists";

    private CohortDisplayNameRules() {
    }

    /**
     * Rejects the cohort with 409 when another active cohort has the same
     * display name. A cohort without display name is accepted.
     * @param cohorts persistence for Course Cohorts
     * @param cohort cohort being created or updated
     */
    public static void assertAvailable(CourseCohortRepository cohorts, CourseCohort cohort) {
        if (isTaken(cohorts, cohort.getSettings(), cohort.getId())) {
            throw new NameConflictException(NameConflictException.Code.COURSE_COHORT_NAME_TAKEN, DUPLICATE_MESSAGE);
        }
    }

    /**
     * Read-only form of {@link #assertAvailable}: whether another active cohort
     * already uses the display name of these settings, compared the same way.
     * @param cohorts persistence for Course Cohorts
     * @param settings settings of the cohort being created or updated
     * @param cohortId identifier of that cohort, null before it is persisted
     * @return true when another active cohort has the same display name
     */
    public static boolean isTaken(CourseCohortRepository cohorts, Map<String, Object> settings, UUID cohortId) {
        String nameKey = NameKeys.normalize(displayNameOf(settings));
        return nameKey != null && cohorts.findAllByActiveTrue()
                .stream()
                .filter(other -> !Objects.equals(other.getId(), cohortId))
                .anyMatch(other -> nameKey.equals(NameKeys.normalize(displayNameOf(other.getSettings()))));
    }

    /**
     * Applies {@link #assertAvailable} only when an update changes the
     * display name.
     * @param cohorts persistence for Course Cohorts
     * @param cohort cohort being updated, with its new settings
     * @param changedSettings settings keys present in the update
     */
    public static void assertAvailableIfChanged(CourseCohortRepository cohorts, CourseCohort cohort,
                                                Map<String, Object> changedSettings) {
        if (changedSettings.containsKey(CohortSettingsValidator.DISPLAY_NAME_KEY)) {
            assertAvailable(cohorts, cohort);
        }
    }

    private static String displayNameOf(Map<String, Object> settings) {
        if (settings == null) {
            return null;
        }
        Object value = WireKeys.toDocument(settings).get(CohortSettingsValidator.DISPLAY_NAME_KEY);
        return value instanceof String text ? text : null;
    }
}

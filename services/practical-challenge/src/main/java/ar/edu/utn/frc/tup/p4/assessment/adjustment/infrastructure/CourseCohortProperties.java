package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the closed-course check of the grade adjustments.
 *
 * @param enabled whether an adjustment on a closed course is refused
 * @param cohortPath gateway path template with the {@code {courseCohortId}} placeholder
 * @param audience service-token audience
 * @param scope service-token scope, one of those the course service accepts for reading a cohort
 */
@ConfigurationProperties(prefix = "app.assessment.course-cohort")
@SuppressWarnings("PMD.CommentSize")
public record CourseCohortProperties(boolean enabled, String cohortPath, String audience, String scope) {

    /** Validates the properties at startup. */
    public CourseCohortProperties {
        requireText(cohortPath, "app.assessment.course-cohort.cohort-path");
        requireText(audience, "app.assessment.course-cohort.audience");
        requireText(scope, "app.assessment.course-cohort.scope");
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " cannot be blank");
        }
    }
}

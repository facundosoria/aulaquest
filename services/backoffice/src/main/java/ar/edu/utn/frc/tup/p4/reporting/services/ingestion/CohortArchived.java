package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import java.util.Map;
import java.util.UUID;

/**
 * Final academic status counts of an archived cohort, ready to be stored.
 *
 * @param courseId cohort identifier (the course id of every report)
 * @param organizationId organization that owns the cohort
 * @param validatedEnrollments active VALIDATED enrollments when archived
 * @param statusCounts enrollments by final status code, as Courses has them
 */
public record CohortArchived(
        String courseId,
        UUID organizationId,
        int validatedEnrollments,
        Map<String, Integer> statusCounts) {

    /**
     * Creates a copy with the given organization id.
     *
     * @param targetOrganizationId organization identifier
     * @return copy with resolved organization
     */
    public CohortArchived withOrganizationId(UUID targetOrganizationId) {
        return new CohortArchived(courseId, targetOrganizationId,
                validatedEnrollments, statusCounts);
    }
}

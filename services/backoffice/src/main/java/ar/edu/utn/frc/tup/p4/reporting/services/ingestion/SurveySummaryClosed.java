package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCsatCounts;

import java.util.UUID;

/**
 * Normalized representation of closed survey metrics for ingestion.
 *
 * @param courseId course identifier
 * @param organizationId organization that owns the course
 * @param eligibleStudents total eligible students
 * @param submissions total student submissions received
 * @param csatCounts CSAT ratings breakdown, or null if omitted
 * @param npsCounts NPS score breakdown, or null if omitted
 */
@SuppressWarnings("PMD.CommentSize")
public record SurveySummaryClosed(
        String courseId,
        UUID organizationId,
        Integer eligibleStudents,
        Integer submissions,
        SurveyCsatCounts csatCounts,
        NpsCounts npsCounts) {

    /**
     * Creates a copy with the given organization id.
     *
     * @param targetOrganizationId organization identifier
     * @return copy with resolved organization
     */
    public SurveySummaryClosed withOrganizationId(UUID targetOrganizationId) {
        return new SurveySummaryClosed(courseId, targetOrganizationId, eligibleStudents, submissions,
                csatCounts, npsCounts);
    }
}

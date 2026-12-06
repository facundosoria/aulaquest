package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseSurveyCounts;

import java.util.List;
import java.util.Optional;

/**
 * Access to the survey summaries behind the CSAT and NPS KPIs, resolved inside
 * the scope of the caller (HU13).
 */
public interface SurveySummaryQuery {

    /**
     * Counts of one course for the survey metrics, if available.
     *
     * @param courseId course identifier
     * @return the course survey counts with NPS, or empty when none exists
     */
    Optional<CourseSurveyCounts> findCourseCounts(String courseId);

    /**
     * Counts of every visible course for the platform aggregate.
     *
     * @return the counts of every course, in course order
     */
    List<CourseSurveyCounts> findPlatformCounts();
}

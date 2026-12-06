package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.util.Objects;

/**
 * Survey aggregate of one course, tagged with the course.
 *
 * @param courseId course the aggregate belongs to
 * @param counts the survey aggregate
 * @param npsCounts the NPS aggregate, or null if not applicable
 */
public record CourseSurveyCounts(String courseId, SurveyCounts counts, NpsCounts npsCounts) {

    /**
     * Backward-compatible constructor before NPS was introduced.
     *
     * @param courseId course the aggregate belongs to
     * @param counts the survey aggregate
     */
    public CourseSurveyCounts(String pCourseId, SurveyCounts pCounts) {
        this(pCourseId, pCounts, null);
    }

    /**
     * Requires the mandatory components: courseId and counts.
     *
     * @throws NullPointerException if the course id or the counts are null
     */
    public CourseSurveyCounts {
        Objects.requireNonNull(courseId, "courseId");
        Objects.requireNonNull(counts, "counts");
    }
}

package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.CourseCohortProperties;

import org.springframework.stereotype.Component;

/**
 * Refuses to adjust a grade once the course of the attempt is closed, because the Motor has
 * already closed the grades of an archived cohort. The check is off until the gateway grants the
 * scope that reads the cohort.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ClosedCourseGuard {

    /** Safe message of the conflict. */
    static final String CLOSED_MESSAGE = "The course is closed, so the grade can no longer be adjusted.";

    /** Reads the state of the cohort. */
    private final CourseCohortPort cohorts;

    /** Tells whether the check is on. */
    private final CourseCohortProperties properties;

    /**
     * Creates the guard.
     * @param courseCohorts the course service
     * @param cohortProperties the check configuration
     */
    public ClosedCourseGuard(CourseCohortPort courseCohorts, CourseCohortProperties cohortProperties) {
        this.cohorts = courseCohorts;
        this.properties = cohortProperties;
    }

    /**
     * Rejects the adjustment when the cohort of the attempt is closed. An attempt without a cohort
     * is not checked: it has no course to close.
     * @param courseCohortId the cohort retained by the attempt, possibly blank
     * @throws GradeAdjustmentConflictException if the course is closed
     */
    public void assertOpen(String courseCohortId) {
        if (isClosed(courseCohortId)) {
            throw new GradeAdjustmentConflictException(CLOSED_MESSAGE);
        }
    }

    /**
     * Tells whether the course of the attempt is closed, for the operations that answer the
     * closed course with their own conflict. It is {@code false} while the check is off and for an
     * attempt without a cohort. When the course service cannot say, it throws
     * {@code CourseCohortUnavailableException}.
     * @param courseCohortId the cohort retained by the attempt, possibly blank
     * @return {@code true} only when the course service reports the cohort as closed
     */
    public boolean isClosed(String courseCohortId) {
        if (!properties.enabled() || courseCohortId == null || courseCohortId.isBlank()) {
            return false;
        }
        return cohorts.isClosed(courseCohortId);
    }
}

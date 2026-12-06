package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Global outcome status of a course grade summary calculation.
 */
public enum CourseGradeSummaryStatus {
    /** Summary data is available and computed for the cohort. */
    AVAILABLE,
    /** No attempt data or students exist for the cohort. */
    NO_DATA
}

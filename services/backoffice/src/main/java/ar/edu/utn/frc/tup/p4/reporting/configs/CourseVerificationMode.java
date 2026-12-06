package ar.edu.utn.frc.tup.p4.reporting.configs;

/**
 * How the courses of an organization summary are checked against their
 * organization (reporting.organization-summary.course-verification).
 */
public enum CourseVerificationMode {

    /** Every selected course is checked in course-service; failures close. */
    ENFORCE,

    /** No course is checked and course-service is never called. */
    OFF
}

package ar.edu.utn.frc.tup.p4.entities;

/**
 * Role held by the authenticated user in a Course Cohort, as resolved for
 * membership checks.
 */
public enum CohortMembershipRole {

    /** Student with a validated, active Enrollment in the cohort. */
    STUDENT,

    /** Teaching access to the cohort. */
    PROFESSOR,

    /** Read-only access to the cohort. */
    PROFESSOR_READ_ONLY,

    /** Full management access to the cohort. */
    GESTOR
}

package ar.edu.utn.frc.tup.p4.entities;

/**
 * Roles assigned to a professor within a Course Cohort.
 *
 * <p>The second, narrower axis of authorization: it answers "what may this
 * person do in this cohort", apart from the platform role carried in
 * {@code X-User-Roles}. A PROFESSOR can hold any of these values, and a GESTOR
 * manages cohorts without holding an assignment at all.
 */
public enum CohortProfessorRole {

    /** Management access to the cohort. */
    GESTOR,

    /** Teaching access to the cohort. */
    PROFESSOR,

    /** Read-only access to the cohort. */
    PROFESSOR_READ_ONLY
}

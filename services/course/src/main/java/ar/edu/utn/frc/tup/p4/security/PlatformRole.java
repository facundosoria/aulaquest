package ar.edu.utn.frc.tup.p4.security;

/**
 * Platform roles injected by the API Gateway in the X-User-Roles header.
 *
 * <p>Each value becomes a {@code ROLE_} authority, so the SpEL checks and
 * {@link CurrentUserProvider} agree on the same names. They answer "who is the
 * person", apart from what that person may do in a Course Cohort, which is
 * {@link ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole}.
 */
public enum PlatformRole {

    /**
     * System administrator with operational and backoffice privileges. It is
     * not part of the academic management of a Course Cohort: it does not
     * manage cohorts, nor the official roster of their students, the way
     * GESTOR and PROFESSOR do.
     */
    ADMIN,

    /**
     * Academic manager with global management and resolution privileges
     * over all cohorts, without needing an assignment in each of them.
     */
    GESTOR,

    /**
     * Teacher/professor with edition and grading privileges on the Course
     * Cohorts it is assigned to.
     */
    PROFESSOR,

    /**
     * Student. It may only enroll itself with a Course Cohort invitation code;
     * no management operation is available to it.
     */
    STUDENT;

    /** String constant for ADMIN role. */
    public static final String ROLE_ADMIN = "ADMIN";

    /** String constant for GESTOR role. */
    public static final String ROLE_GESTOR = "GESTOR";

    /** String constant for PROFESSOR role. */
    public static final String ROLE_PROFESSOR = "PROFESSOR";

    /** String constant for STUDENT role. */
    public static final String ROLE_STUDENT = "STUDENT";
}

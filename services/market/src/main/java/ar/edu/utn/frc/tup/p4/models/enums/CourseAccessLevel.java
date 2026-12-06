package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Access a professor needs on a course cohort (US-7369 T01).
 *
 * <p>It is what an operation asks for, not what Cursos grants: the
 * membership service checks the reply of Cursos against it.</p>
 */
public enum CourseAccessLevel {

    /**
     * Read the course market: management listing, offer detail and
     * summaries.
     */
    READ,

    /**
     * Change the course offer: create, edit and change the status of an
     * offer.
     */
    WRITE
}

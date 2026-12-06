package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Access level granted to a student over the repository of their attempt.
 */
public enum AccessLevel {

    /**
     * The student has no repository access; the backend is the only writer.
     */
    NONE,

    /**
     * The student may read the repository but never write to it.
     */
    READ_ONLY
}

package ar.edu.utn.frc.tup.p4.enums;

/**
 * Lifecycle status of an {@link ar.edu.utn.frc.tup.p4.entities.AttemptEntity},
 * derived from its submission and execution markers.
 */
public enum AttemptStatus {

    /**
     * The student has started the attempt and has not submitted a solution
     * yet. The solution can still be freely rewritten.
     */
    IN_PROGRESS,

    /**
     * The student's solution was submitted. It is frozen from this point on:
     * no further submission is accepted, regardless of whether the sandbox
     * could be reached.
     */
    SUBMITTED,

    /**
     * The sandbox has returned a result for the submitted solution. Reserved
     * for when the sandbox result callback is implemented; nothing sets this
     * status yet.
     */
    EXECUTED
}

package ar.edu.utn.frc.tup.p4.entities;

/** Lifecycle of a piece of course content. */
public enum CourseContentStatus {

    /** The upload URL was issued; the object has not been verified yet. */
    PENDING,

    /** Available to whoever can see it: a verified file, or a link. */
    READY
}

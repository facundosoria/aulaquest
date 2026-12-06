package ar.edu.utn.frc.tup.p4.entities;

/**
 * How the users service classified the account behind a roster email, which
 * decides the mail the student gets and the steps the link leads through.
 */
public enum InvitationKind {

    /** Already has an active account; only has to enter the course code. */
    EXISTING,

    /** The student has no account yet and registers from the link. */
    NEW,

    /** Started registering before; the link resumes where they stopped. */
    RESUME
}

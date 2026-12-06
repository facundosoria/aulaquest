package ar.edu.utn.frc.tup.p4.enums;

/**
 * The function a standalone JavaScript challenge executes as. It is a property of what the
 * challenge runs, chosen by its author; it is not the actor authorization of the catalog
 * ({@code supported_roles}: PROFESSOR, STUDENT) and it is never inferred from the catalog
 * capability {@code BOTH}. Constant names are persisted and a stable contract.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ExecutionFunction {

    /** The challenge runs server-side code. */
    BACKEND,

    /** The challenge runs browser-facing code. */
    FRONTEND
}

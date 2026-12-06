package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

/**
 * Permissions of a teacher device credential over its challenge repository.
 *
 * <p>{@link #READ_ONLY} allows clone, fetch and pull. {@link #READ_WRITE} also
 * allows push. There is no write-only mode, and a credential never grants more
 * than its owner's current challenge access.
 */
public enum TeacherGitAccessMode {

    /** Clone, fetch and pull only. */
    READ_ONLY,

    /** Clone, fetch, pull and push. */
    READ_WRITE
}

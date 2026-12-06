package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * The caller already owns a live group with the requested name, ignoring case.
 */
public class TeacherGitCredentialGroupNameConflictException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a fixed safe message.
     */
    public TeacherGitCredentialGroupNameConflictException() {
        super("A credential group with this name already exists");
    }
}

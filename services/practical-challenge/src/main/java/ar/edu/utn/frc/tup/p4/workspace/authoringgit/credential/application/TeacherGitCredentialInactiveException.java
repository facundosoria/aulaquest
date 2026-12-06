package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Access of an expired or revoked credential cannot be reduced because the
 * credential is not active.
 */
public class TeacherGitCredentialInactiveException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a fixed safe message.
     */
    public TeacherGitCredentialInactiveException() {
        super("Only an active credential can have its access reduced");
    }
}

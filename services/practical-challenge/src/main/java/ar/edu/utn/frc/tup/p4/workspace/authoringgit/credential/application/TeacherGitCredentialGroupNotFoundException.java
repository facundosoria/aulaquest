package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * A credential group is absent, belongs to another owner or belongs to another
 * organization. The answer is the same generic 404.
 */
public class TeacherGitCredentialGroupNotFoundException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a fixed generic message.
     */
    public TeacherGitCredentialGroupNotFoundException() {
        super("Credential group not found");
    }
}

package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Thrown when the one-line command renderer is not wired yet. The creation
 * fails before persisting a bootstrap, so no unusable one-use proof is left
 * behind while the command module is not integrated.
 */
public class TeacherGitCommandNotConfiguredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the single public message.
     */
    public TeacherGitCommandNotConfiguredException() {
        super("The teacher Git command renderer is not configured");
    }
}

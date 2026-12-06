package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Thrown when the canonical external origin of the clone command is missing or
 * unsafe. Creation fails without persisting a bootstrap, instead of rendering
 * a command toward a host taken from the request.
 */
public class TeacherGitBaseUrlNotConfiguredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the single public message.
     */
    public TeacherGitBaseUrlNotConfiguredException() {
        super("The canonical external base URL of the teacher Git command is not configured");
    }
}

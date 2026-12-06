package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Thrown when a bootstrap cannot be exchanged. The same generic message is
 * used for an unknown, expired or already consumed bootstrap, so the answer
 * does not leak which state the proof had.
 */
public class TeacherGitBootstrapInvalidException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the single public message.
     */
    public TeacherGitBootstrapInvalidException() {
        super("The bootstrap is not usable");
    }
}

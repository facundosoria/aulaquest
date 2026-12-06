package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

/**
 * Signals that a staged push body exceeded the configured bound. The message is
 * safe for the client and carries no upstream information.
 */
public class TeacherGitRequestTooLargeException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message safe explanation
     */
    public TeacherGitRequestTooLargeException(String message) {
        super(message);
    }
}

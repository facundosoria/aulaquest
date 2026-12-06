package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

/**
 * The upstream Git provider could not be reached or did not answer. The message
 * is safe for the client and never carries the upstream URL or credential.
 */
public class TeacherGitUpstreamException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message safe explanation
     */
    public TeacherGitUpstreamException(String message) {
        super(message);
    }
}

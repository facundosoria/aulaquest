package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

/**
 * A malformed or unsupported Git Smart HTTP message received from a teacher
 * client. The message is safe to show to the client: it never carries a token,
 * an upstream URL or a repository credential.
 */
public class TeacherGitProtocolException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe message.
     * @param message the safe explanation
     */
    public TeacherGitProtocolException(String message) {
        super(message);
    }
}

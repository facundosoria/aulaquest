package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

/**
 * A teacher Git request that cannot be served because the challenge binding,
 * the repository or the upstream credential is not available. The message is
 * safe for the client.
 */
public class TeacherGitAccessException extends RuntimeException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message safe explanation
     */
    public TeacherGitAccessException(String message) {
        super(message);
    }
}

package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

/**
 * A push whose ref updates or required capabilities are refused by the teacher
 * route's ref policy, as opposed to a framing or parsing failure of the
 * protocol itself. The message is safe to show to the client: it never carries
 * a token, an upstream URL or a repository credential.
 */
public class TeacherGitRefPolicyException extends TeacherGitProtocolException {

    /** Serial form of the error. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe message.
     * @param message the safe explanation
     */
    public TeacherGitRefPolicyException(String message) {
        super(message);
    }
}

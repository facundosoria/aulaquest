package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * The serializable mutation exhausted its bounded retries before any external
 * effect. The platform answers a safe 503 and never claims success.
 */
public class TeacherGitSerializationUnavailableException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a fixed safe message.
     */
    public TeacherGitSerializationUnavailableException() {
        super("The operation could not be serialized, try again");
    }
}

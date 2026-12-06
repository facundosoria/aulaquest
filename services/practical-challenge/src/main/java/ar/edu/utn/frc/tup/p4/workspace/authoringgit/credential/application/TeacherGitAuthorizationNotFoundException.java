package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Thrown when an authorization is revoked by a caller that does not own it, or
 * when the id does not exist for the challenge.
 */
public class TeacherGitAuthorizationNotFoundException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the single public message.
     */
    public TeacherGitAuthorizationNotFoundException() {
        super("The teacher Git authorization was not found");
    }
}

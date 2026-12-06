package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * The {@code text/plain} exchange needs the challenge id so the caller can
 * prove which challenge the returned bearer belongs to.
 */
public class TeacherGitChallengeIdRequiredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with its public detail.
     */
    public TeacherGitChallengeIdRequiredException() {
        super("Accept: text/plain requires challenge_id.");
    }
}

package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when a professor asks to retry the provisioning of a challenge that is
 * not FAILED: it is either still being created or already READY, so there is
 * nothing to requeue.
 */
public class ChallengeNotFailedException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a challenge.
     * @param challengeId the challenge id
     */
    public ChallengeNotFailedException(String challengeId) {
        super("The provisioning of challenge " + challengeId + " has not failed; it cannot be retried");
    }
}

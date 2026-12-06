package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import java.util.List;

/**
 * Thrown when a save would leave the authoring content of a practical
 * challenge incomplete. The content is stored by this service, so an invalid
 * configuration is never persisted: the professor keeps the work in progress
 * in the editor and the save explains what is left.
 */
public class IncompleteChallengeContentException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the pieces that are missing.
     * @param missing the missing pieces, never a credential
     */
    public IncompleteChallengeContentException(List<String> missing) {
        super("The challenge content is incomplete; it is missing: " + String.join(", ", missing));
    }
}

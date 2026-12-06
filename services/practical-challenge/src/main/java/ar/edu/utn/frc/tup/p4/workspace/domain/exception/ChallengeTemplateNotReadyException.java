package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when the challenge template repository a student repository is about
 * to be generated from is not ready to be used as a template: it is missing,
 * it is public, or it is not marked as a template. The raw provider error is
 * replaced by this failure, whose message names exactly what is missing, so the
 * professor fixes the challenge template instead of the student receiving a
 * provider error.
 */
public class ChallengeTemplateNotReadyException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message.
     * @param message a message that names what is missing, never a credential
     */
    public ChallengeTemplateNotReadyException(String message) {
        super(message);
    }
}

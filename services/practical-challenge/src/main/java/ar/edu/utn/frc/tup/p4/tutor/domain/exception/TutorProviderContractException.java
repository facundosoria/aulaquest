package ar.edu.utn.frc.tup.p4.tutor.domain.exception;

/**
 * Thrown when the tutor provider returns a response that violates the port
 * contract.
 */
public class TutorProviderContractException extends RuntimeException {

    /**
     * Serial version identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a safe diagnostic message.
     * @param message the contract violation
     */
    public TutorProviderContractException(String message) {
        super(message);
    }

    /**
     * Creates a contract error that preserves its parsing cause.
     * @param message safe contract diagnostic
     * @param cause invalid provider or identifier value
     */
    public TutorProviderContractException(String message, Throwable cause) {
        super(message, cause);
    }
}

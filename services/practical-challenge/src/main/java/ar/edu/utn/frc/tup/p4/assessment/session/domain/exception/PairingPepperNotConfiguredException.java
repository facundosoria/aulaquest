package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the pepper the codes are hashed with cannot be resolved from the
 * secret store, so no code can be issued or checked. The message never names the
 * reference, which could hold the secret itself.
 */
public class PairingPepperNotConfiguredException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public PairingPepperNotConfiguredException() {
        super("The pairing code pepper is not configured");
    }
}

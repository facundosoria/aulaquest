package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

/**
 * Thrown when the contract version header is missing or names a major the server does not support (CON-200).
 */
@SuppressWarnings("PMD.CommentSize")
public class UnsupportedContractVersionException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the public message. */
    public UnsupportedContractVersionException() {
        super("The X-Assessment-Contract header is missing or names an unsupported contract version");
    }
}

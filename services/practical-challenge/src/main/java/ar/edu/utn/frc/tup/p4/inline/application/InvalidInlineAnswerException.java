package ar.edu.utn.frc.tup.p4.inline.application;

/**
 * Thrown when an autosaved answer does not fit the challenge: a range
 * outside the code, an unknown blank or an option that is not offered.
 */
public class InvalidInlineAnswerException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     * @param message what is wrong with the answer
     */
    public InvalidInlineAnswerException(String message) {
        super(message);
    }
}

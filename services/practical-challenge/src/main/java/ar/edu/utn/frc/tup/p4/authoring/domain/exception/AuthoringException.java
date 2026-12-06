package ar.edu.utn.frc.tup.p4.authoring.domain.exception;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.springframework.http.HttpStatus;

/**
 * Failure of the authoring copilot flow that is translated into the common
 * {@code application/problem+json} envelope. The message is safe to expose: it
 * never carries a provider response, a prompt, a snapshot or a token.
 */
public class AuthoringException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** Stable error code of the response. */
    private final PracticalErrorCode code;

    /** HTTP status of the response. */
    private final HttpStatus status;

    /**
     * Creates the failure.
     * @param httpStatus the HTTP status
     * @param errorCode the stable error code
     * @param message the safe detail
     */
    public AuthoringException(HttpStatus httpStatus, PracticalErrorCode errorCode, String message) {
        super(message);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /**
     * Creates the failure with its cause.
     * @param httpStatus the HTTP status
     * @param errorCode the stable error code
     * @param message the safe detail
     * @param cause the underlying failure
     */
    public AuthoringException(HttpStatus httpStatus, PracticalErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /**
     * Returns the stable error code.
     * @return the code
     */
    public PracticalErrorCode getCode() {
        return code;
    }

    /**
     * Returns the HTTP status.
     * @return the status
     */
    public HttpStatus getStatus() {
        return status;
    }
}

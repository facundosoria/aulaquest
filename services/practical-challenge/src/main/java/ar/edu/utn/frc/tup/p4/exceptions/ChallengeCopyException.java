package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * A practical challenge copy that cannot be produced. It carries the HTTP
 * status and the stable error code the problem answer publishes, so the
 * service never decides the wire shape of its own failure.
 */
public class ChallengeCopyException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** HTTP status of the answer. */
    private final HttpStatus status;

    /** Stable machine-readable code of the answer. */
    private final PracticalErrorCode code;

    /**
     * Creates the exception.
     * @param httpStatus the HTTP status of the answer
     * @param errorCode the stable machine-readable code
     * @param message the public detail
     */
    public ChallengeCopyException(HttpStatus httpStatus, PracticalErrorCode errorCode, String message) {
        super(message);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /**
     * Creates the exception with its upstream cause.
     * @param httpStatus the HTTP status of the answer
     * @param errorCode the stable machine-readable code
     * @param message the public detail
     * @param cause the upstream failure
     */
    public ChallengeCopyException(HttpStatus httpStatus, PracticalErrorCode errorCode, String message,
            Throwable cause) {
        super(message, cause);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /** @return the HTTP status of the answer */
    public HttpStatus getStatus() {
        return status;
    }

    /** @return the stable machine-readable code */
    public PracticalErrorCode getCode() {
        return code;
    }
}

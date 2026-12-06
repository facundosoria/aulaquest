package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Refusal of an operation on the run of the tests against the original code of
 * a bug-fixing challenge, with the status and the code it answers.
 */
public class BugFixBaselineException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Status of the answer. */
    private final HttpStatus status;

    /** Stable code of the answer. */
    private final PracticalErrorCode code;

    /** Structured details of the answer. */
    private final java.util.Map<String, Object> params;

    /**
     * Creates the refusal.
     * @param httpStatus status of the answer
     * @param errorCode stable code of the answer
     * @param detail human-readable detail
     */
    public BugFixBaselineException(HttpStatus httpStatus, PracticalErrorCode errorCode, String detail) {
        super(detail);
        this.status = httpStatus;
        this.code = errorCode;
        this.params = java.util.Map.of();
    }

    /**
     * Creates the refusal with structured details.
     * @param httpStatus status of the answer
     * @param errorCode stable code of the answer
     * @param detail human-readable detail
     * @param details structured details, under their snake_case wire names
     */
    public BugFixBaselineException(HttpStatus httpStatus, PracticalErrorCode errorCode, String detail,
            java.util.Map<String, Object> details) {
        super(detail);
        this.status = httpStatus;
        this.code = errorCode;
        this.params = java.util.Map.copyOf(details);
    }

    /**
     * Preserves a downstream failure while returning a safe public detail.
     * @param httpStatus status of the answer
     * @param errorCode stable code of the answer
     * @param detail safe human-readable detail
     * @param cause original downstream failure
     */
    public BugFixBaselineException(HttpStatus httpStatus, PracticalErrorCode errorCode, String detail, Throwable cause) {
        super(detail, cause);
        this.status = httpStatus;
        this.code = errorCode;
        this.params = java.util.Map.of();
    }

    /**
     * Status of the answer.
     * @return the status
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * Stable code of the answer.
     * @return the code
     */
    public PracticalErrorCode getCode() {
        return code;
    }

    /**
     * Structured details of the answer.
     * @return the details, never null
     */
    public java.util.Map<String, Object> getParams() {
        return params;
    }
}

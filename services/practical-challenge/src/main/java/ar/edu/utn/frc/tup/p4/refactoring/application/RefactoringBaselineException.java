package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Failure of the refactoring baseline flow with its HTTP status and error code.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public class RefactoringBaselineException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** HTTP status of the failure. */
    private final HttpStatus status;

    /** Wire error code of the failure. */
    private final PracticalErrorCode code;

    /**
     * Creates the failure.
     * @param httpStatus HTTP status
     * @param errorCode wire error code
     * @param detail detail message
     */
    public RefactoringBaselineException(HttpStatus httpStatus, PracticalErrorCode errorCode, String detail) {
        super(detail);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /**
     * Creates the failure with its cause.
     * @param httpStatus HTTP status
     * @param errorCode wire error code
     * @param detail detail message
     * @param cause original failure
     */
    public RefactoringBaselineException(HttpStatus httpStatus, PracticalErrorCode errorCode, String detail,
            Throwable cause) {
        super(detail, cause);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /**
     * HTTP status of the failure.
     * @return the status
     */
    public HttpStatus status() {
        return status;
    }

    /**
     * HTTP status of the failure.
     * @return the status
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * Wire error code of the failure.
     * @return the code
     */
    public PracticalErrorCode code() {
        return code;
    }

    /**
     * Wire error code of the failure.
     * @return the code
     */
    public PracticalErrorCode getCode() {
        return code;
    }
}

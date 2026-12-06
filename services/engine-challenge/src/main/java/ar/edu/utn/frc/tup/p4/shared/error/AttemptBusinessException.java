package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Base exception for stable HU07 business errors. */
public abstract class AttemptBusinessException extends RuntimeException {

    private static final long serialVersionUID = 1L;
    /** Stable machine-readable code. */
    private final String code;
    /** HTTP status. */
    private final HttpStatus status;

    /** Creates a typed business error.
     * @param errorCode stable error code
     * @param httpStatus HTTP status
     * @param detail human-readable detail
     */
    protected AttemptBusinessException(String errorCode, HttpStatus httpStatus, String detail) {
        super(detail);
        this.code = errorCode;
        this.status = httpStatus;
    }

    /** Creates a typed business error preserving the original failure.
     * @param errorCode stable error code
     * @param httpStatus HTTP status
     * @param detail human-readable detail
     * @param cause failure that triggered this error
     */
    protected AttemptBusinessException(
            String errorCode, HttpStatus httpStatus, String detail, Throwable cause) {
        super(detail, cause);
        this.code = errorCode;
        this.status = httpStatus;
    }

    /** @return stable machine-readable code */
    public String getCode() {
        return code;
    }

    /** @return HTTP status */
    public HttpStatus getStatus() {
        return status;
    }
}

package ar.edu.utn.frc.tup.p4.common.exceptions;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.Serial;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Base business exception for Backoffice adhering to RFC 9457 ProblemDetail.
 */
@SuppressWarnings("PMD.CommentSize")
public class BackofficeException extends ResponseStatusException {

    /** Serialization version UID. */
    @Serial
    private static final long serialVersionUID = 1L;

    /** Error code identifying the failure cause. */
    private final BackofficeErrorCode errorCode;

    /** Contextual parameters associated with the error. */
    private final Map<String, Object> params;

    /** Per-field validation errors when applicable. */
    private final List<Map<String, Object>> errors;

    /**
     * Creates a business exception with full details.
     *
     * @param status HTTP status code
     * @param code machine-readable error code
     * @param paramsMap key-value interpolation parameters
     * @param errorsList per-field validation error list
     * @param detail human-readable error description
     * @param cause underlying throwable cause
     */
    public BackofficeException(HttpStatus status, BackofficeErrorCode code,
                               Map<String, Object> paramsMap,
                               List<Map<String, Object>> errorsList,
                               String detail, Throwable cause) {
        super(status != null ? status : (code != null ? code.getHttpStatus() : HttpStatus.INTERNAL_SERVER_ERROR),
                detail, cause);
        this.errorCode = code != null ? code : BackofficeErrorCode.fromHttpStatus(status);
        this.params = paramsMap != null ? Collections.unmodifiableMap(paramsMap) : Collections.emptyMap();
        this.errors = errorsList != null ? Collections.unmodifiableList(errorsList) : Collections.emptyList();
    }

    /**
     * Creates a business exception with code, params, detail and cause.
     *
     * @param status HTTP status code
     * @param code machine-readable error code
     * @param paramsMap key-value interpolation parameters
     * @param detail human-readable error description
     * @param cause underlying throwable cause
     */
    public BackofficeException(HttpStatus status, BackofficeErrorCode code,
                               Map<String, Object> paramsMap, String detail, Throwable cause) {
        this(status, code, paramsMap, Collections.emptyList(), detail, cause);
    }

    /**
     * Creates a business exception with code, params and detail.
     *
     * @param status HTTP status code
     * @param code machine-readable error code
     * @param paramsMap key-value interpolation parameters
     * @param detail human-readable error description
     */
    public BackofficeException(HttpStatus status, BackofficeErrorCode code,
                               Map<String, Object> paramsMap, String detail) {
        this(status, code, paramsMap, Collections.emptyList(), detail, null);
    }

    /**
     * Creates a business exception with code and detail.
     *
     * @param status HTTP status code
     * @param code machine-readable error code
     * @param detail human-readable error description
     */
    public BackofficeException(HttpStatus status, BackofficeErrorCode code, String detail) {
        this(status, code, Collections.emptyMap(), Collections.emptyList(), detail, null);
    }

    /**
     * Creates a business exception with status and message.
     *
     * @param status HTTP status code
     * @param message human-readable error description
     */
    public BackofficeException(HttpStatus status, String message) {
        this(status, BackofficeErrorCode.fromHttpStatus(status), Collections.emptyMap(),
                Collections.emptyList(), message, null);
    }

    /**
     * Creates a business exception with status, message and cause.
     *
     * @param status HTTP status code
     * @param message human-readable error description
     * @param cause underlying throwable cause
     */
    public BackofficeException(HttpStatus status, String message, Throwable cause) {
        this(status, BackofficeErrorCode.fromHttpStatus(status), Collections.emptyMap(),
                Collections.emptyList(), message, cause);
    }

    /**
     * Returns the machine-readable error code.
     *
     * @return BackofficeErrorCode instance
     */
    public BackofficeErrorCode getErrorCode() {
        return errorCode;
    }

    /**
     * Returns the machine-readable error code alias for ProblemDetail.
     *
     * @return BackofficeErrorCode instance
     */
    public BackofficeErrorCode getCode() {
        return errorCode;
    }

    /**
     * Returns contextual parameters for message interpolation.
     *
     * @return unmodifiable map of parameter names and values
     */
    public Map<String, Object> getParams() {
        return params;
    }

    /**
     * Returns per-field validation error details.
     *
     * @return unmodifiable list of error item maps
     */
    public List<Map<String, Object>> getErrors() {
        return errors;
    }

    /**
     * Returns the human-readable reason detail message.
     *
     * @return reason string without HTTP status prefix
     */
    @Override
    public String getMessage() {
        String reason = getReason();
        return reason != null ? reason : super.getMessage();
    }
}

package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A rejection carrying the stable error contract: the HTTP {@code status}, the
 * business {@code code} the frontend branches on, the {@code params} it
 * interpolates and the human {@code detail} kept as a fallback.
 *
 * <p>Business rules throw this instead of a bare {@code ResponseStatusException}
 * so the caller receives the specific {@link CourseErrorCodeDto} rather than a
 * generic status code.
 */
@SuppressWarnings("PMD.CommentSize")
public class CourseException extends ResponseStatusException {

    private static final long serialVersionUID = 1L;

    /** HTTP status to answer with. */
    private final HttpStatus status;

    /** Stable error code the client branches on. */
    private final CourseErrorCodeDto code;

    /** Values the frontend interpolates for the code. */
    private final Map<String, Object> params;

    /**
     * Creates the rejection.
     *
     * @param httpStatus HTTP status to answer with
     * @param errorCode stable error code the client branches on
     * @param errorParams values the frontend interpolates, may be null for none
     * @param detail human-readable explanation kept as the fallback text
     */
    public CourseException(HttpStatus httpStatus, CourseErrorCodeDto errorCode,
            Map<String, Object> errorParams, String detail) {
        this(httpStatus, errorCode, errorParams, detail, null);
    }

    /**
     * Creates the rejection keeping what caused it, for the logs only.
     *
     * @param httpStatus HTTP status to answer with
     * @param errorCode stable error code the client branches on
     * @param errorParams values the frontend interpolates, may be null for none
     * @param detail human-readable explanation kept as the fallback text
     * @param cause failure behind the rejection, or {@code null}
     */
    public CourseException(HttpStatus httpStatus, CourseErrorCodeDto errorCode,
            Map<String, Object> errorParams, String detail, Throwable cause) {
        super(httpStatus, detail, cause);
        this.status = httpStatus;
        this.code = errorCode;
        // Map.copyOf rejects null values, so a params map carrying one would
        // turn the business rejection into an unhandled 500.
        this.params = errorParams == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(errorParams));
    }

    /**
     * Creates the rejection without interpolation params, the common case for
     * business rules that only need their stable code.
     *
     * @param httpStatus HTTP status to answer with
     * @param errorCode stable error code the client branches on
     * @param detail human-readable explanation kept as the fallback text
     */
    public CourseException(HttpStatus httpStatus, CourseErrorCodeDto errorCode, String detail) {
        this(httpStatus, errorCode, Map.of(), detail);
    }

    /**
     * @return the HTTP status to answer with
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * @return the stable error code the client branches on
     */
    public CourseErrorCodeDto getCode() {
        return code;
    }

    /**
     * @return the values the frontend interpolates for the code
     */
    public Map<String, Object> getParams() {
        return params;
    }

    /**
     * @return the human-readable detail kept as the fallback text
     */
    public String getDetail() {
        return getReason();
    }
}

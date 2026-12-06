package ar.edu.utn.frc.tup.p4.common.exceptions;

import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Collections;
import java.util.Map;

/**
 * Thrown when an external dependency is not available (HTTP 503).
 */
public class ExternalServiceUnavailableException extends BackofficeException {

    /** Serialization version of the exception. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception keeping the original failure.
     *
     * @param message description of the unavailable dependency
     * @param cause original failure
     */
    public ExternalServiceUnavailableException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, BackofficeErrorCode.SERVICE_UNAVAILABLE,
                Collections.emptyMap(), Collections.emptyList(), message, cause);
    }

    /**
     * Creates the exception naming the dependency.
     *
     * @param dependency name of the unavailable service
     * @param message description of the failure
     * @param cause original failure
     */
    public ExternalServiceUnavailableException(String dependency, String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, BackofficeErrorCode.SERVICE_UNAVAILABLE,
                dependency != null ? Map.of("dependency", dependency) : Collections.emptyMap(),
                Collections.emptyList(), message, cause);
    }
}

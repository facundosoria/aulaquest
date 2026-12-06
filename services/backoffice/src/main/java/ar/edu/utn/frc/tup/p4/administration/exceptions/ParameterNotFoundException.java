package ar.edu.utn.frc.tup.p4.administration.exceptions;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.Map;

/**
 * Domain exception thrown when a requested global parameter does not exist.
 */
public class ParameterNotFoundException extends BackofficeException {

    /** Serialization version UID. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with key parameter.
     *
     * @param key registry key that was not found
     */
    public ParameterNotFoundException(String key) {
        super(HttpStatus.NOT_FOUND, BackofficeErrorCode.BACKOFFICE_PARAMETER_NOT_FOUND,
                Map.of("key", key != null ? key : ""), "Parameter not found with key: " + key);
    }
}

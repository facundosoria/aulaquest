package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

/**
 * Thrown when a chest request breaks business rules that depend on several
 * fields or on the prize kind (US-12002 CA1, CA2). Carries every violation at
 * once, so the wizard can mark all of them.
 */
@Getter
public class ChestInvalidParametersException extends MarketException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Detail of the problem response. */
    public static final String DEFAULT_MESSAGE = "Los parámetros del cofre son inválidos.";

    /** Field errors in request order. */
    private final List<FieldErrorApi> errors;

    /**
     * Builds the exception with the default message.
     *
     * @param fieldErrors violations in request order
     */
    public ChestInvalidParametersException(List<FieldErrorApi> fieldErrors) {
        this(fieldErrors, null);
    }

    /**
     * Builds the exception with the default message, keeping the exception
     * whose errors were rewritten (US-12002 T05).
     *
     * @param fieldErrors violations in request order
     * @param cause original exception, may be null
     */
    public ChestInvalidParametersException(List<FieldErrorApi> fieldErrors, Throwable cause) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, Map.of(), DEFAULT_MESSAGE, cause);
        this.errors = fieldErrors != null ? List.copyOf(fieldErrors) : List.of();
    }
}

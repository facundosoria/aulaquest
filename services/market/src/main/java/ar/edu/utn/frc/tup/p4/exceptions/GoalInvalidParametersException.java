package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

/**
 * Thrown when collective goal parameters violate cross-field business rules
 * defined in section 3.1 of the collective goal specification (US-9465).
 * Answers 400 {@code VALIDATION_ERROR} with one coded entry per field.
 */
@Getter
public class GoalInvalidParametersException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Default message for collective goal parameter validation failures.
     */
    public static final String DEFAULT_MESSAGE = "Los parámetros de la meta colectiva son inválidos.";

    /**
     * Field-level validation violations.
     */
    private final List<FieldErrorApi> errors;

    /**
     * Constructs the exception with a default message and a list of field errors.
     *
     * @param fieldErrors list of field validation errors
     */
    public GoalInvalidParametersException(List<FieldErrorApi> fieldErrors) {
        this(DEFAULT_MESSAGE, fieldErrors);
    }

    /**
     * Constructs the exception with a custom message and a list of field errors.
     *
     * @param message explanatory error message
     * @param fieldErrors list of field validation errors
     */
    public GoalInvalidParametersException(String message, List<FieldErrorApi> fieldErrors) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, Map.of(), message);
        this.errors = fieldErrors != null ? List.copyOf(fieldErrors) : List.of();
    }

    /**
     * Convenience constructor for a single field error.
     *
     * @param fieldName name of the invalid field
     * @param message explanatory error message
     */
    public GoalInvalidParametersException(String fieldName, String message) {
        this(message, List.of(new FieldErrorApi(fieldName, message)));
    }
}

package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * A 400 VALIDATION_ERROR raised by a service, carrying the same per-field
 * {@code errors} entries a Bean Validation failure answers with. Used when the
 * rule depends on data, such as a value that must exist in system_parameter,
 * or on the whole payload, such as a duplicated item.
 */
public class FieldValidationException extends ResponseStatusException {

    private static final long serialVersionUID = 1L;

    /** Per-field violations, in the order they were found. */
    private final transient List<FieldValidationErrorDto> errors;

    /**
     * Creates the rejection.
     *
     * @param fieldErrors per-field violations, at least one
     */
    public FieldValidationException(List<FieldValidationErrorDto> fieldErrors) {
        super(HttpStatus.BAD_REQUEST, fieldErrors.stream()
                .map(error -> error.getField() + ": " + error.getMessage())
                .reduce((left, right) -> left + "; " + right)
                .orElse("Invalid request"));
        this.errors = List.copyOf(fieldErrors);
    }

    /**
     * @return the per-field violations
     */
    public List<FieldValidationErrorDto> getErrors() {
        return errors;
    }
}

package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Validation strategy for BOOLEAN parameter values (SL-02).
 */
@Component
@NoArgsConstructor
public final class BooleanValidationStrategy implements ParameterValidationStrategy {

    /**
     * Default field name for validation error reports.
     */
    private static final String FIELD_NAME = "value";

    @Override
    public boolean supports(String valueType) {
        return "BOOLEAN".equalsIgnoreCase(valueType);
    }

    @Override
    public ValidationResult validate(String paramKey, Object value, Object validationRules) {
        if (value == null) {
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.EMPTY_VALUE,
                    "Parameter value cannot be null for " + paramKey));
        }

        if (value instanceof Boolean) {
            return ValidationResult.valid();
        }

        if (value instanceof String str) {
            String trimmed = str.trim();
            if ("true".equalsIgnoreCase(trimmed) || "false".equalsIgnoreCase(trimmed)) {
                return ValidationResult.valid();
            }
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.WRONG_TYPE,
                    "Value for " + paramKey + " must be a boolean (true/false), got: '" + str + "'"));
        }

        return ValidationResult.invalid(new ValidationError(
                FIELD_NAME,
                ValidationErrorCode.WRONG_TYPE,
                "Value for " + paramKey + " must be a boolean, got: " + value.getClass().getSimpleName()));
    }
}


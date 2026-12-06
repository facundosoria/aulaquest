package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;

/**
 * Service for dynamically validating parameter values using polymorphic
 * strategies (SL-02). Replaces hardcoded switch statements with strategy dispatch.
 */
public interface ParameterValidationService {

    /**
     * Validates a candidate value against a definition without throwing.
     *
     * @param definition parameter definition with metadata and validation rules
     * @param value candidate value to validate
     * @return validation result with the valid flag and the error details
     */
    ValidationResult validate(ParameterDefinition definition, Object value);

    /**
     * Validates a candidate value by definition key, without throwing.
     *
     * @param paramKey parameter identifier
     * @param value candidate value to validate
     * @return validation result with the valid flag and the error details
     * @throws ParameterNotFoundException if the definition does not exist
     */
    ValidationResult validate(String paramKey, Object value);

    /**
     * Validates a candidate value against a definition, throwing if invalid.
     *
     * @param definition parameter definition with metadata and validation rules
     * @param value candidate value to validate
     * @throws InvalidParameterValueException if the value is malformed (400)
     * @throws BusinessRuleViolationException if a business rule fails (422)
     */
    void validateOrThrow(ParameterDefinition definition, Object value);

    /**
     * Looks the definition up by key, then validates (400, or 422 on a rule).
     *
     * @param paramKey parameter identifier
     * @param value candidate value to validate
     * @throws ParameterNotFoundException if the definition does not exist
     * @throws InvalidParameterValueException if the value is malformed (400)
     */
    void validateOrThrow(String paramKey, Object value);
}

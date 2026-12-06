package ar.edu.utn.frc.tup.p4.administration.services.strategies;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;

/**
 * Strategy interface for validating parameter values according to their data type
 * and declarative validation rules (SL-02).
 */
public interface ParameterValidationStrategy {

    /**
     * Checks if this strategy handles the given value type.
     *
     * @param valueType value type name (INTEGER, DECIMAL, BOOLEAN, STRING, OBJECT)
     * @return true if handled, false otherwise
     */
    boolean supports(String valueType);

    /**
     * Validates a candidate value against declarative rules without throwing.
     *
     * @param paramKey identifier of the parameter (e.g. PAR-12)
     * @param value candidate value to validate
     * @param validationRules declarative constraints or null
     * @return validation result with a flag and the error items with stable codes
     */
    ValidationResult validate(String paramKey, Object value, Object validationRules);
}

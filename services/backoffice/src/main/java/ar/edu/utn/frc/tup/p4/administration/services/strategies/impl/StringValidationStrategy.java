package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.StrategyValidationHelper;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Validation strategy for STRING/TEXT parameter values (SL-02).
 * Enforces text validity, non-blank default, length limits and optional
 * regex patterns.
 */
@Component
@NoArgsConstructor
public final class StringValidationStrategy implements ParameterValidationStrategy {

    /**
     * Default field name for validation error reports.
     */
    private static final String FIELD_NAME = "value";

    @Override
    public boolean supports(String valueType) {
        return "STRING".equalsIgnoreCase(valueType) || "TEXT".equalsIgnoreCase(valueType);
    }

    @Override
    public ValidationResult validate(String paramKey, Object value, Object validationRules) {
        if (value == null) {
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.EMPTY_VALUE,
                    "Parameter value cannot be null for " + paramKey));
        }

        if (!(value instanceof String str)) {
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.WRONG_TYPE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " must be a text string, got: " + value.getClass().getSimpleName()));
        }

        List<ValidationError> errors = new ArrayList<>();
        Map<String, Object> rules = StrategyValidationHelper.asMap(validationRules);

        boolean allowBlank = Boolean.TRUE.equals(rules.get("allow_blank"));
        if (!allowBlank && str.isBlank()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.EMPTY_VALUE,
                    StrategyValidationHelper.VALUE_FOR + paramKey + " must be a non-blank string"));
        }

        Optional<Long> minLengthOpt = StrategyValidationHelper.extractLong(rules, "min_length");
        if (minLengthOpt.isPresent() && str.length() < minLengthOpt.get()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " must have at least " + minLengthOpt.get() + " characters"));
        }

        Optional<Long> maxLengthOpt = StrategyValidationHelper.extractLong(rules, "max_length");
        if (maxLengthOpt.isPresent() && str.length() > maxLengthOpt.get()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " must not exceed " + maxLengthOpt.get() + " characters"));
        }

        validatePattern(paramKey, str, rules, errors);

        return errors.isEmpty() ? ValidationResult.valid() : ValidationResult.invalid(errors);
    }

    private void validatePattern(String paramKey, String str, Map<String, Object> rules,
                                 List<ValidationError> errors) {
        Object patternObj = rules.get("pattern");
        if (!(patternObj instanceof String patternStr) || patternStr.isBlank()) {
            return;
        }
        try {
            if (!Pattern.compile(patternStr).matcher(str).matches()) {
                errors.add(new ValidationError(
                        FIELD_NAME,
                        ValidationErrorCode.INVALID_STRUCTURE,
                        StrategyValidationHelper.VALUE_FOR + paramKey
                                + " does not match required pattern: " + patternStr));
            }
        } catch (PatternSyntaxException e) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.INVALID_STRUCTURE,
                    "Invalid regex pattern configured for " + paramKey + ": " + patternStr));
        }
    }
}

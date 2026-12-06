package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.StrategyValidationHelper;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Validation strategy for INTEGER parameter values (SL-02).
 * Enforces whole numbers and optional min/max boundaries.
 */
@Component
@NoArgsConstructor
public final class IntegerValidationStrategy implements ParameterValidationStrategy {

    /**
     * Default field name for validation error reports.
     */
    private static final String FIELD_NAME = "value";

    /**
     * Rule key for minimum bound.
     */
    private static final String MIN = "min";

    /**
     * Rule key for maximum bound.
     */
    private static final String MAX = "max";

    @Override
    public boolean supports(String valueType) {
        return "INTEGER".equalsIgnoreCase(valueType);
    }

    @Override
    public ValidationResult validate(String paramKey, Object value, Object validationRules) {
        if (value == null) {
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.EMPTY_VALUE,
                    "Parameter value cannot be null for " + paramKey));
        }

        Map<String, Object> rules = StrategyValidationHelper.asMap(validationRules);

        Long actualNumber;
        try {
            actualNumber = extractWholeNumber(paramKey, value, rules);
        } catch (NumberExtractionException e) {
            return ValidationResult.invalid(new ValidationError(FIELD_NAME, e.getErrorCode(), e.getMessage()));
        }

        Optional<Long> minOpt = StrategyValidationHelper.extractLong(rules, MIN);
        Optional<Long> maxOpt = StrategyValidationHelper.extractLong(rules, MAX);
        boolean belowMin = minOpt.isPresent() && actualNumber < minOpt.get();
        boolean aboveMax = maxOpt.isPresent() && actualNumber > maxOpt.get();
        if (belowMin || aboveMax) {
            Map<String, Object> params = new LinkedHashMap<>();
            minOpt.ifPresent(m -> params.put(MIN, m));
            maxOpt.ifPresent(m -> params.put(MAX, m));
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    params,
                    rangeMessage(paramKey, rules)));
        }
        return ValidationResult.valid();
    }

    private Long extractWholeNumber(String paramKey, Object value, Map<String, Object> rules) {
        if (value instanceof Number number) {
            double doubleVal = number.doubleValue();
            if (Double.isNaN(doubleVal) || Double.isInfinite(doubleVal) || doubleVal != Math.floor(doubleVal)) {
                throw new NumberExtractionException(
                        ValidationErrorCode.NOT_WHOLE_NUMBER,
                        hasBounds(rules)
                                ? rangeMessage(paramKey, rules)
                                : StrategyValidationHelper.VALUE_FOR + paramKey
                                        + " must be a whole integer number, got: " + value);
            }
            return number.longValue();
        }
        throw new NumberExtractionException(
                ValidationErrorCode.WRONG_TYPE,
                StrategyValidationHelper.VALUE_FOR + paramKey
                        + " must be an integer number, got: " + value.getClass().getSimpleName());
    }

    private static boolean hasBounds(Map<String, Object> rules) {
        return StrategyValidationHelper.extractLong(rules, "min").isPresent()
                || StrategyValidationHelper.extractLong(rules, "max").isPresent();
    }

    // The same text tells a value out of range and one that is not whole.
    private static String rangeMessage(String paramKey, Map<String, Object> rules) {
        Optional<Long> min = StrategyValidationHelper.extractLong(rules, "min");
        Optional<Long> max = StrategyValidationHelper.extractLong(rules, "max");
        String prefix = StrategyValidationHelper.VALUE_FOR + paramKey + " must be an integer ";
        if (min.isPresent() && max.isPresent()) {
            return prefix + "between " + min.get() + " and " + max.get();
        }
        if (min.isPresent()) {
            return prefix + "greater than or equal to " + min.get();
        }
        return prefix + "less than or equal to " + max.orElseThrow();
    }

    /**
     * Signals a value that is not a whole number, with a stable error code.
     */
    private static final class NumberExtractionException extends RuntimeException {

        /**
         * Serialization version of this exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Stable validation error code.
         */
        private final String errorCode;

        NumberExtractionException(String code, String message) {
            super(message);
            this.errorCode = code;
        }

        String getErrorCode() {
            return errorCode;
        }
    }
}

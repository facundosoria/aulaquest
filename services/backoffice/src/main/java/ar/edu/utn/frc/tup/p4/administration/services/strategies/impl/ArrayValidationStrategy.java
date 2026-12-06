package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.services.impl.EmailDomainRules;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.StrategyValidationHelper;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Validation strategy for ARRAY/LIST parameter values (SL-02).
 * Enforces list data type, element boundaries and structural rules
 * like email domains.
 */
@Component
@NoArgsConstructor
public final class ArrayValidationStrategy implements ParameterValidationStrategy {

    /**
     * Default field name for validation error reports.
     */
    private static final String FIELD_NAME = "value";

    /**
     * Name of the structural rule that checks a list of email domains.
     */
    private static final String EMAIL_DOMAINS_RULE = "email_domains";

    @Override
    public boolean supports(String valueType) {
        return "ARRAY".equalsIgnoreCase(valueType) || "LIST".equalsIgnoreCase(valueType);
    }

    @Override
    public ValidationResult validate(String paramKey, Object value, Object validationRules) {
        if (value == null) {
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.EMPTY_VALUE,
                    "Parameter value cannot be null for " + paramKey));
        }

        if (!(value instanceof List<?> list)) {
            return ValidationResult.invalid(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.WRONG_TYPE,
                    "Value for " + paramKey + " must be a list or array, got: " + value.getClass().getSimpleName()));
        }

        List<ValidationError> errors = new ArrayList<>();
        Map<String, Object> rules = StrategyValidationHelper.asMap(validationRules);

        Optional<Long> minItemsOpt = StrategyValidationHelper.extractLong(rules, "min_items");
        if (minItemsOpt.isPresent() && list.size() < minItemsOpt.get()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    "Value for " + paramKey + " must contain at least " + minItemsOpt.get() + " items"));
        }

        Optional<Long> maxItemsOpt = StrategyValidationHelper.extractLong(rules, "max_items");
        if (maxItemsOpt.isPresent() && list.size() > maxItemsOpt.get()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    "Value for " + paramKey + " must not exceed " + maxItemsOpt.get() + " items"));
        }

        String ruleName = String.valueOf(rules.getOrDefault("rule", ""));
        if (EMAIL_DOMAINS_RULE.equalsIgnoreCase(ruleName)) {
            try {
                EmailDomainRules.validate(paramKey, value);
            } catch (InvalidParameterValueException ex) {
                errors.add(new ValidationError(
                        FIELD_NAME,
                        ValidationErrorCode.INVALID_STRUCTURE,
                        ex.getMessage()));
            }
        }

        return errors.isEmpty() ? ValidationResult.valid() : ValidationResult.invalid(errors);
    }
}

package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.services.impl.StructureRules;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.StrategyValidationHelper;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Validation strategy for OBJECT/JSON_STRUCTURE parameter values (SL-02).
 * Validates JSON structures, required keys, property counts, numeric value
 * bounds and, through {@link StructureRelationRules}, relational constraints
 * (e.g. initial_lives <= max_lives).
 */
@Slf4j
@Component
@NoArgsConstructor
public final class JsonStructureValidationStrategy implements ParameterValidationStrategy {

    /**
     * Default field name for validation error reports.
     */
    private static final String FIELD_NAME = "value";

    @Override
    public boolean supports(String valueType) {
        return "OBJECT".equalsIgnoreCase(valueType) || "JSON_STRUCTURE".equalsIgnoreCase(valueType);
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
        List<ValidationError> errors = new ArrayList<>();

        if (value instanceof List<?>) {
            // Only a known rule reads a list (the level curve does)
            return applyRule(paramKey, value, rules, errors) ? resultOf(errors) : wrongType(paramKey, value);
        }
        if (!(value instanceof Map<?, ?> map)) {
            return wrongType(paramKey, value);
        }

        boolean ruleApplied = applyRule(paramKey, value, rules, errors);
        validatePropertyCount(paramKey, map, rules, errors);
        validateRequiredKeys(paramKey, map, rules, errors);
        validateNumericValues(paramKey, map, rules, errors);
        if (!ruleApplied) {
            StructureRelationRules.validate(paramKey, map, rules, errors);
        }

        return resultOf(errors);
    }

    private boolean applyRule(String paramKey, Object value, Map<String, Object> rules,
                              List<ValidationError> errors) {
        String ruleName = String.valueOf(rules.getOrDefault("rule", ""));
        if (ruleName.isBlank()) {
            return false;
        }
        try {
            StructureRules.validateByRule(ruleName, paramKey, value);
        } catch (BusinessRuleViolationException ex) {
            Map<String, Object> errorParams = ex.getParams() != null
                    ? ex.getParams() : Collections.emptyMap();
            errors.add(ValidationError.builder()
                    .field(FIELD_NAME)
                    .code(ValidationErrorCode.BUSINESS_RULE_VIOLATION)
                    .domainCode(ex.getErrorCode())
                    .params(errorParams)
                    .message(ex.getReason())
                    .build());
        } catch (InvalidParameterValueException ex) {
            Map<String, Object> errorParams = ex.getParams() != null
                    ? ex.getParams() : Collections.emptyMap();
            errors.add(ValidationError.builder()
                    .field(FIELD_NAME)
                    .code(ValidationErrorCode.RULE_VIOLATION)
                    .domainCode(ex.getErrorCode())
                    .params(errorParams)
                    .message(ex.getMessage())
                    .build());
        } catch (IllegalArgumentException ex) {
            // Not a predefined canonical rule: only the declarative checks apply
            log.debug("Rule '{}' is not canonical; declarative checks only", ruleName);
            return false;
        }
        return true;
    }

    private ValidationResult resultOf(List<ValidationError> errors) {
        return errors.isEmpty() ? ValidationResult.valid() : ValidationResult.invalid(errors);
    }

    private ValidationResult wrongType(String paramKey, Object value) {
        return ValidationResult.invalid(new ValidationError(
                FIELD_NAME,
                ValidationErrorCode.WRONG_TYPE,
                StrategyValidationHelper.VALUE_FOR + paramKey
                        + " must be a JSON object/map, got: " + value.getClass().getSimpleName()));
    }

    private void validatePropertyCount(String paramKey, Map<?, ?> map, Map<String, Object> rules,
                                       List<ValidationError> errors) {
        Optional<Long> minProps = StrategyValidationHelper.extractLong(rules, "min_properties");
        if (minProps.isPresent() && map.size() < minProps.get()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " requires at least " + minProps.get() + " properties, got: " + map.size()));
        }

        Optional<Long> maxProps = StrategyValidationHelper.extractLong(rules, "max_properties");
        if (maxProps.isPresent() && map.size() > maxProps.get()) {
            errors.add(new ValidationError(
                    FIELD_NAME,
                    ValidationErrorCode.OUT_OF_RANGE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " allows at most " + maxProps.get() + " properties, got: " + map.size()));
        }
    }

    private void validateRequiredKeys(String paramKey, Map<?, ?> map, Map<String, Object> rules,
                                      List<ValidationError> errors) {
        List<String> requiredKeys = StrategyValidationHelper.extractStringList(rules, "required_keys");
        for (String reqKey : requiredKeys) {
            if (!map.containsKey(reqKey)) {
                errors.add(new ValidationError(
                        reqKey,
                        ValidationErrorCode.REQUIRED_FIELD_MISSING,
                        StrategyValidationHelper.VALUE_FOR + paramKey
                                + " is missing required key: '" + reqKey + "'"));
            }
        }
    }

    private void validateNumericValues(String paramKey, Map<?, ?> map, Map<String, Object> rules,
                                       List<ValidationError> errors) {
        Optional<Double> valueMin = StrategyValidationHelper.extractDouble(rules, "value_min");
        Optional<Double> valueMax = StrategyValidationHelper.extractDouble(rules, "value_max");

        if (valueMin.isEmpty() && valueMax.isEmpty()) {
            return;
        }

        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getValue() instanceof Number num)) {
                errors.add(new ValidationError(
                        String.valueOf(entry.getKey()),
                        ValidationErrorCode.WRONG_TYPE,
                        "Property '" + entry.getKey() + "' for " + paramKey + " must be a numeric value"));
                continue;
            }
            double val = num.doubleValue();
            if (valueMin.isPresent() && val < valueMin.get()) {
                errors.add(new ValidationError(
                        String.valueOf(entry.getKey()),
                        ValidationErrorCode.OUT_OF_RANGE,
                        "Property '" + entry.getKey() + "' for " + paramKey
                                + " must be greater than or equal to " + valueMin.get()));
            }
            if (valueMax.isPresent() && val > valueMax.get()) {
                errors.add(new ValidationError(
                        String.valueOf(entry.getKey()),
                        ValidationErrorCode.OUT_OF_RANGE,
                        "Property '" + entry.getKey() + "' for " + paramKey
                                + " must be less than or equal to " + valueMax.get()));
            }
        }
    }
}

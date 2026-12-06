package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Implementation of {@link ParameterValidationService} leveraging Spring-managed
 * validation strategies (SL-02).
 */
@Service
@RequiredArgsConstructor
public class ParameterValidationServiceImpl implements ParameterValidationService {

    /**
     * Injected list of available parameter validation strategies.
     */
    private final List<ParameterValidationStrategy> strategies;

    /**
     * Repository for querying parameter definitions metadata.
     */
    private final ParameterDefinitionRepository parameterDefinitionRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public ValidationResult validate(ParameterDefinition definition, Object value) {
        if (definition == null) {
            throw new IllegalArgumentException("Parameter definition cannot be null");
        }

        String valueType = definition.getValueType();
        ParameterValidationStrategy strategy = strategies.stream()
                .filter(s -> s.supports(valueType))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "No validation strategy found for value type: " + valueType));

        return strategy.validate(definition.getParamKey(), value, definition.getValidationRules());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ValidationResult validate(String paramKey, Object value) {
        ParameterDefinition definition = parameterDefinitionRepository.findById(paramKey)
                .orElseThrow(() -> new ParameterNotFoundException(paramKey));

        return validate(definition, value);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void validateOrThrow(ParameterDefinition definition, Object value) {
        ValidationResult result = validate(definition, value);
        if (!result.isValid()) {
            throw rejectionOf(definition, result);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void validateOrThrow(String paramKey, Object value) {
        ParameterDefinition definition = parameterDefinitionRepository.findById(paramKey)
                .orElseThrow(() -> new ParameterNotFoundException(paramKey));

        validateOrThrow(definition, value);
    }

    private RuntimeException rejectionOf(ParameterDefinition definition, ValidationResult result) {
        if (result.getErrors().isEmpty()) {
            return new InvalidParameterValueException(BackofficeErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("key", definition.getParamKey()),
                    "Invalid parameter value for " + definition.getParamKey());
        }
        ValidationError first = result.getErrors().get(0);
        BackofficeErrorCode primaryCode = mapPrimaryCode(first);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("key", definition.getParamKey());
        if (first.getParams() != null && !first.getParams().isEmpty()) {
            params.putAll(first.getParams());
        }
        if (first.getField() != null && !first.getField().isBlank()) {
            params.put("field", first.getField());
        }
        List<Map<String, Object>> errorList = result.getErrors().stream()
                .map(err -> toErrorMap(err))
                .toList();

        if (ValidationErrorCode.BUSINESS_RULE_VIOLATION.equals(first.getCode())
                || primaryCode == BackofficeErrorCode.BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID
                || primaryCode == BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING
                || primaryCode == BackofficeErrorCode.BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID) {
            return new BusinessRuleViolationException(primaryCode, params, errorList, first.getMessage());
        }
        return new InvalidParameterValueException(primaryCode, params, errorList, first.getMessage());
    }

    private static Map<String, Object> toErrorMap(ValidationError err) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("field", err.getField() != null ? err.getField() : "value");
        BackofficeErrorCode fieldCode = err.getDomainCode() != null
                ? err.getDomainCode()
                : mapFieldCode(err.getCode());
        item.put("code", fieldCode.name());
        item.put("params", err.getParams() != null ? err.getParams() : Collections.emptyMap());
        item.put("message", err.getMessage());
        return item;
    }

    private static BackofficeErrorCode mapPrimaryCode(ValidationError first) {
        if (first.getDomainCode() != null && first.getDomainCode() != BackofficeErrorCode.VALIDATION_ERROR) {
            return first.getDomainCode();
        }
        if (ValidationErrorCode.BUSINESS_RULE_VIOLATION.equals(first.getCode())) {
            return BackofficeErrorCode.VALIDATION_ERROR;
        }
        return mapFieldCode(first.getCode());
    }

    private static BackofficeErrorCode mapFieldCode(String code) {
        if (code == null) {
            return BackofficeErrorCode.VALIDATION_ERROR;
        }
        return switch (code) {
            case ValidationErrorCode.OUT_OF_RANGE -> BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE;
            case ValidationErrorCode.WRONG_TYPE, ValidationErrorCode.NOT_WHOLE_NUMBER,
                    ValidationErrorCode.INVALID_STRUCTURE ->
                    BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT;
            case ValidationErrorCode.RULE_VIOLATION ->
                    BackofficeErrorCode.VALIDATION_ERROR;
            case ValidationErrorCode.EMPTY_VALUE, ValidationErrorCode.REQUIRED_FIELD_MISSING ->
                    BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_REQUIRED;
            default -> BackofficeErrorCode.VALIDATION_ERROR;
        };
    }
}

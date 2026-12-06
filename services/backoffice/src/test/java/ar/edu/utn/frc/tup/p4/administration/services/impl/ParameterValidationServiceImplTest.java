package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterValidationServiceImpl Tests")
class ParameterValidationServiceImplTest {

    @Mock
    private ParameterValidationStrategy strategy;

    @Mock
    private ParameterDefinitionRepository repository;

    /** Code of a value that breaks a business rule of its key, which the PUT answers with 422. */
    private static final String BUSINESS_RULE_VIOLATION = "BUSINESS_RULE_VIOLATION";

    private ParameterValidationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ParameterValidationServiceImpl(List.of(strategy), repository);
    }

    @Test
    @DisplayName("validate(definition, value) should delegate to matching strategy and return result")
    void validate_matchingStrategy_delegates() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("test.param")
                .valueType("INTEGER")
                .validationRules(null)
                .build();

        when(strategy.supports("INTEGER")).thenReturn(true);
        when(strategy.validate(eq("test.param"), eq(100), any())).thenReturn(ValidationResult.valid());

        // WHEN
        ValidationResult result = service.validate(definition, 100);

        // THEN
        assertTrue(result.isValid());
        verify(strategy).validate(eq("test.param"), eq(100), any());
    }

    @Test
    @DisplayName("validate(definition, value) should throw IllegalStateException when no strategy matches")
    void validate_unsupportedValueType_throwsException() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("test.param")
                .valueType("UNKNOWN_TYPE")
                .build();

        when(strategy.supports("UNKNOWN_TYPE")).thenReturn(false);

        // WHEN
        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> service.validate(definition, 100)
        );

        // THEN
        assertEquals("No validation strategy found for value type: UNKNOWN_TYPE", ex.getMessage());
    }

    @Test
    @DisplayName("validate(definition, value) should throw IllegalArgumentException when definition is null")
    void validate_nullDefinition_throwsException() {
        // GIVEN / WHEN
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> service.validate((ParameterDefinition) null, 100)
        );

        // THEN
        assertEquals("Parameter definition cannot be null", ex.getMessage());
    }

    @Test
    @DisplayName("validate(key, value) should find definition in repository and validate")
    void validateByKey_existingDefinition_validates() {
        // GIVEN
        String key = "test.key";
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key)
                .valueType("INTEGER")
                .build();

        when(repository.findById(key)).thenReturn(Optional.of(definition));
        when(strategy.supports("INTEGER")).thenReturn(true);
        when(strategy.validate(eq(key), eq(50), any())).thenReturn(ValidationResult.valid());

        // WHEN
        ValidationResult result = service.validate(key, 50);

        // THEN
        assertTrue(result.isValid());
        verify(strategy).validate(eq(key), eq(50), any());
    }

    @Test
    @DisplayName("validate(key, value) should throw ParameterNotFoundException when definition missing")
    void validateByKey_nonExistentDefinition_throwsException() {
        // GIVEN
        String key = "missing.key";
        when(repository.findById(key)).thenReturn(Optional.empty());

        // WHEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> service.validate(key, 50)
        );

        // THEN
        assertEquals("Parameter not found with key: missing.key", ex.getMessage());
    }

    @Test
    @DisplayName("validateOrThrow(definition, value) should not throw when valid")
    void validateOrThrow_valid_doesNotThrow() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("test.param")
                .valueType("INTEGER")
                .build();

        when(strategy.supports("INTEGER")).thenReturn(true);
        when(strategy.validate(eq("test.param"), eq(100), any())).thenReturn(ValidationResult.valid());

        // WHEN / THEN
        assertDoesNotThrow(() -> service.validateOrThrow(definition, 100));
    }

    @Test
    @DisplayName("validateOrThrow(definition, value) should throw InvalidParameterValueException when invalid")
    void validateOrThrow_invalid_throwsException() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("test.param")
                .valueType("INTEGER")
                .build();

        ValidationError error = new ValidationError("value", ValidationErrorCode.OUT_OF_RANGE, "Out of bounds");
        when(strategy.supports("INTEGER")).thenReturn(true);
        when(strategy.validate(eq("test.param"), eq(999), any())).thenReturn(ValidationResult.invalid(error));

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> service.validateOrThrow(definition, 999)
        );

        // THEN
        assertEquals("Out of bounds", ex.getMessage());
    }

    @Test
    @DisplayName("validateOrThrow(definition, value) should throw BusinessRuleViolationException when a business rule fails")
    void validateOrThrow_businessRuleViolationError_throwsBusinessRuleViolation() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-01")
                .valueType("OBJECT")
                .build();

        ValidationError error = new ValidationError("value", BUSINESS_RULE_VIOLATION, "XP values must increase");
        when(strategy.supports("OBJECT")).thenReturn(true);
        when(strategy.validate(eq("PAR-01"), eq(500), any())).thenReturn(ValidationResult.invalid(error));

        // WHEN
        BusinessRuleViolationException ex = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(definition, 500)
        );

        // THEN
        assertEquals("XP values must increase", ex.getReason());
    }

    @Test
    @DisplayName("validateOrThrow(key, value) should throw BusinessRuleViolationException when a business rule fails")
    void validateOrThrowByKey_businessRuleViolationError_throwsBusinessRuleViolation() {
        // GIVEN
        String key = "PAR-09";
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key)
                .valueType("OBJECT")
                .build();

        ValidationError error = new ValidationError("value", BUSINESS_RULE_VIOLATION, "Level curve needs ten levels");
        when(repository.findById(key)).thenReturn(Optional.of(definition));
        when(strategy.supports("OBJECT")).thenReturn(true);
        when(strategy.validate(eq(key), eq(9), any())).thenReturn(ValidationResult.invalid(error));

        // WHEN
        BusinessRuleViolationException ex = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(key, 9)
        );

        // THEN
        assertEquals("Level curve needs ten levels", ex.getReason());
    }

    @Test
    @DisplayName("validateOrThrow(key, value) should throw when invalid")
    void validateOrThrowByKey_invalid_throwsException() {
        // GIVEN
        String key = "test.key";
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key)
                .valueType("INTEGER")
                .build();

        ValidationError error = new ValidationError("value", ValidationErrorCode.OUT_OF_RANGE, "Invalid key value");
        when(repository.findById(key)).thenReturn(Optional.of(definition));
        when(strategy.supports("INTEGER")).thenReturn(true);
        when(strategy.validate(eq(key), eq(-1), any())).thenReturn(ValidationResult.invalid(error));

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> service.validateOrThrow(key, -1)
        );

        // THEN
        assertEquals("Invalid key value", ex.getMessage());
    }

    @Test
    @DisplayName("validateOrThrow(definition, value) should throw InvalidParameterValueException (400) for a rule violation")
    void validateOrThrow_ruleViolationError_throwsInvalidParameterValue() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-12")
                .valueType("OBJECT")
                .build();

        ValidationError error = new ValidationError("value", ValidationErrorCode.RULE_VIOLATION,
                "initial_lives <= max_lives is required");
        when(strategy.supports("OBJECT")).thenReturn(true);
        when(strategy.validate(eq("PAR-12"), eq(5), any())).thenReturn(ValidationResult.invalid(error));

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> service.validateOrThrow(definition, 5)
        );

        // THEN
        assertEquals("initial_lives <= max_lives is required", ex.getMessage());
        assertEquals(BackofficeErrorCode.VALIDATION_ERROR, ex.getErrorCode());
    }

    @Test
    @DisplayName("validateOrThrow(definition, value) should name the key when the result is invalid without errors")
    void validateOrThrow_invalidWithoutErrors_throwsGenericMessage() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("test.param")
                .valueType("INTEGER")
                .build();

        when(strategy.supports("INTEGER")).thenReturn(true);
        when(strategy.validate(eq("test.param"), eq(7), any())).thenReturn(ValidationResult.invalid(List.of()));

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> service.validateOrThrow(definition, 7)
        );

        // THEN
        assertEquals("Invalid parameter value for test.param", ex.getMessage());
    }
}


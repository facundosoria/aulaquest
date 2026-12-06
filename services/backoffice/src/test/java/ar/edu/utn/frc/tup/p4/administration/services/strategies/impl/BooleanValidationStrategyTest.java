package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("BooleanValidationStrategy Tests")
class BooleanValidationStrategyTest {

    private BooleanValidationStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new BooleanValidationStrategy();
    }

    @Test
    @DisplayName("supports should return true for BOOLEAN")
    void supports_booleanType_returnsTrue() {
        // GIVEN / WHEN / THEN
        assertTrue(strategy.supports("BOOLEAN"));
        assertTrue(strategy.supports("boolean"));
        assertFalse(strategy.supports("STRING"));
    }

    @Test
    @DisplayName("validate should accept boolean literals")
    void validate_booleanLiterals_accepts() {
        // GIVEN
        String key = "test.bool";

        // WHEN / THEN
        ValidationResult resTrue = strategy.validate(key, true, null);
        assertTrue(resTrue.isValid());

        ValidationResult resFalse = strategy.validate(key, false, null);
        assertTrue(resFalse.isValid());
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "TRUE", "false", "FALSE", " true "})
    @DisplayName("validate should accept boolean string representations")
    void validate_booleanStrings_accepts(String value) {
        // GIVEN
        String key = "test.bool";

        // WHEN
        ValidationResult result = strategy.validate(key, value, null);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should reject null")
    void validate_nullValue_returnsInvalid() {
        // GIVEN
        String key = "test.bool";

        // WHEN
        ValidationResult result = strategy.validate(key, null, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
        assertEquals("Parameter value cannot be null for test.bool", result.getErrors().get(0).getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"yes", "no", "1", "0", "maybe"})
    @DisplayName("validate should reject invalid boolean strings")
    void validate_invalidStrings_returnsInvalid(String invalid) {
        // GIVEN
        String key = "test.bool";

        // WHEN
        ValidationResult result = strategy.validate(key, invalid, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be a boolean (true/false)"));
    }

    @Test
    @DisplayName("validate should reject non-boolean object")
    void validate_nonBooleanObject_returnsInvalid() {
        // GIVEN
        String key = "test.bool";

        // WHEN
        ValidationResult result = strategy.validate(key, 123, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be a boolean, got: Integer"));
    }
}


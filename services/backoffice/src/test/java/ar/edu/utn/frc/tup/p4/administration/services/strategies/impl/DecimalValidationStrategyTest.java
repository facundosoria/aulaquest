package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("DecimalValidationStrategy Tests")
class DecimalValidationStrategyTest {

    private DecimalValidationStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new DecimalValidationStrategy();
    }

    @Test
    @DisplayName("supports should return true for DECIMAL")
    void supports_decimalType_returnsTrue() {
        // GIVEN / WHEN / THEN
        assertTrue(strategy.supports("DECIMAL"));
        assertTrue(strategy.supports("decimal"));
        assertFalse(strategy.supports("INTEGER"));
    }

    @Test
    @DisplayName("validate should accept valid decimal numbers")
    void validate_validDecimal_accepts() {
        // GIVEN
        String key = "test.decimal";

        // WHEN / THEN
        ValidationResult res1 = strategy.validate(key, 12.34, null);
        assertTrue(res1.isValid());

        ValidationResult res2 = strategy.validate(key, new BigDecimal("99.99"), null);
        assertTrue(res2.isValid());

        ValidationResult res3 = strategy.validate(key, "50.5", null);
        assertTrue(res3.isValid());
    }

    @Test
    @DisplayName("validate should reject null")
    void validate_nullValue_returnsInvalid() {
        // GIVEN
        String key = "test.decimal";

        // WHEN
        ValidationResult result = strategy.validate(key, null, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
        assertEquals("Parameter value cannot be null for test.decimal", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should enforce minimum decimal boundary")
    void validate_belowMin_returnsInvalid() {
        // GIVEN
        String key = "test.decimal";
        Map<String, Object> rules = Map.of("min", 10.0);

        // WHEN
        ValidationResult result = strategy.validate(key, 9.99, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.decimal must be a number greater than or equal to 10.0",
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should enforce maximum decimal boundary")
    void validate_aboveMax_returnsInvalid() {
        // GIVEN
        String key = "test.decimal";
        Map<String, Object> rules = Map.of("max", 100.0);

        // WHEN
        ValidationResult result = strategy.validate(key, 100.01, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.decimal must be a number less than or equal to 100.0",
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should explain a value outside both bounds as a number between min and max")
    void validate_outsideBothBounds_explainsTheRange() {
        // GIVEN
        String key = "test.decimal";
        Map<String, Object> rules = Map.of("min", 0.5, "max", 99.5);

        // WHEN
        ValidationResult below = strategy.validate(key, 0.25, rules);
        ValidationResult above = strategy.validate(key, 99.75, rules);

        // THEN
        assertEquals("Value for test.decimal must be a number between 0.5 and 99.5",
                below.getErrors().get(0).getMessage());
        assertEquals("Value for test.decimal must be a number between 0.5 and 99.5",
                above.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should enforce decimal scale limit")
    void validate_scaleExceeded_returnsInvalid() {
        // GIVEN
        String key = "test.decimal";
        Map<String, Object> rules = Map.of("scale", 2);

        // WHEN
        ValidationResult result = strategy.validate(key, new BigDecimal("1.234"), rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.decimal must not exceed 2 decimal places", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject invalid non-numeric string")
    void validate_invalidString_returnsInvalid() {
        // GIVEN
        String key = "test.decimal";

        // WHEN
        ValidationResult result = strategy.validate(key, "invalid_num", null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be a valid decimal number"));
    }

    @Test
    @DisplayName("validate should reject unsupported object type")
    void validate_unsupportedObjectType_returnsInvalid() {
        // GIVEN
        String key = "test.decimal";
        Object value = Boolean.TRUE;

        // WHEN
        ValidationResult result = strategy.validate(key, value, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }
}


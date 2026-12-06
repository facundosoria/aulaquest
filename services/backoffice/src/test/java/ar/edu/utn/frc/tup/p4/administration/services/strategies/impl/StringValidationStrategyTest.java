package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("StringValidationStrategy Tests")
class StringValidationStrategyTest {

    private StringValidationStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new StringValidationStrategy();
    }

    @Test
    @DisplayName("supports should return true for STRING and TEXT synonym")
    void supports_stringAndTextTypes_returnsTrue() {
        // GIVEN / WHEN / THEN
        assertTrue(strategy.supports("STRING"));
        assertTrue(strategy.supports("string"));
        assertTrue(strategy.supports("TEXT"));
        assertTrue(strategy.supports("text"));
        assertFalse(strategy.supports("INTEGER"));
    }

    @Test
    @DisplayName("validate should accept non-blank strings without rules")
    void validate_validString_accepts() {
        // GIVEN
        String key = "test.string";

        // WHEN
        ValidationResult result = strategy.validate(key, "Hello World", null);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should reject null")
    void validate_nullValue_returnsInvalid() {
        // GIVEN
        String key = "test.string";

        // WHEN
        ValidationResult result = strategy.validate(key, null, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
        assertEquals("Parameter value cannot be null for test.string", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject blank strings by default")
    void validate_blankString_returnsInvalid() {
        // GIVEN
        String key = "test.string";

        // WHEN
        ValidationResult result = strategy.validate(key, "   ", null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.string must be a non-blank string", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should accept blank strings when allow_blank is true")
    void validate_blankStringAllowed_accepts() {
        // GIVEN
        String key = "test.string";
        Map<String, Object> rules = Map.of("allow_blank", true);

        // WHEN
        ValidationResult result = strategy.validate(key, "  ", rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should enforce minimum length")
    void validate_tooShort_returnsInvalid() {
        // GIVEN
        String key = "test.string";
        Map<String, Object> rules = Map.of("min_length", 5);

        // WHEN
        ValidationResult result = strategy.validate(key, "abc", rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.string must have at least 5 characters", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should enforce maximum length")
    void validate_tooLong_returnsInvalid() {
        // GIVEN
        String key = "test.string";
        Map<String, Object> rules = Map.of("max_length", 3);

        // WHEN
        ValidationResult result = strategy.validate(key, "abcd", rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.string must not exceed 3 characters", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should enforce regex pattern")
    void validate_patternMismatch_returnsInvalid() {
        // GIVEN
        String key = "test.string";
        Map<String, Object> rules = Map.of("pattern", "^[A-Z]{3}$");

        // WHEN
        ValidationResult result = strategy.validate(key, "ab1", rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("does not match required pattern"));
    }

    @Test
    @DisplayName("validate should accept matching regex pattern")
    void validate_patternMatch_accepts() {
        // GIVEN
        String key = "test.string";
        Map<String, Object> rules = Map.of("pattern", "^[A-Z]{3}$");

        // WHEN
        ValidationResult result = strategy.validate(key, "ABC", rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should reject non-string object")
    void validate_nonStringObject_returnsInvalid() {
        // GIVEN
        String key = "test.string";

        // WHEN
        ValidationResult result = strategy.validate(key, 12345, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be a text string, got: Integer"));
    }
}


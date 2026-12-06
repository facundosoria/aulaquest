package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("IntegerValidationStrategy Tests")
class IntegerValidationStrategyTest {

    private IntegerValidationStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new IntegerValidationStrategy();
    }

    @Test
    @DisplayName("supports should return true for INTEGER (case insensitive)")
    void supports_integerType_returnsTrue() {
        // GIVEN / WHEN / THEN
        assertTrue(strategy.supports("INTEGER"));
        assertTrue(strategy.supports("integer"));
        assertFalse(strategy.supports("DECIMAL"));
        assertFalse(strategy.supports("STRING"));
    }

    @Test
    @DisplayName("validate should accept valid whole integer numbers without rules")
    void validate_validIntegerWithoutRules_accepts() {
        // GIVEN
        String key = "test.param";
        int value = 42;

        // WHEN
        ValidationResult result = strategy.validate(key, value, null);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"10", " 25 ", "-5"})
    @DisplayName("validate should reject integer string representations")
    void validate_integerString_rejects(String stringValue) {
        // GIVEN
        String key = "test.param";

        // WHEN
        ValidationResult result = strategy.validate(key, stringValue, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should reject null value")
    void validate_nullValue_returnsInvalid() {
        // GIVEN
        String key = "test.param";

        // WHEN
        ValidationResult result = strategy.validate(key, null, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
        assertEquals("Parameter value cannot be null for test.param", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject floating point numbers with decimal part")
    void validate_decimalNumber_returnsInvalid() {
        // GIVEN
        String key = "test.param";
        double value = 12.34;

        // WHEN
        ValidationResult result = strategy.validate(key, value, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.NOT_WHOLE_NUMBER, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be a whole integer number"));
    }

    @Test
    @DisplayName("validate should reject non-numeric string")
    void validate_nonNumericString_returnsInvalid() {
        // GIVEN
        String key = "test.param";
        String value = "abc";

        // WHEN
        ValidationResult result = strategy.validate(key, value, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be an integer number, got: String"));
    }

    @Test
    @DisplayName("validate should enforce minimum boundary")
    void validate_valueBelowMin_returnsInvalid() {
        // GIVEN
        String key = "test.min";
        long value = 0L;
        Map<String, Object> rules = Map.of("min", 1L);

        // WHEN
        ValidationResult result = strategy.validate(key, value, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.min must be an integer greater than or equal to 1",
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should accept value equal to minimum boundary")
    void validate_valueEqualToMin_accepts() {
        // GIVEN
        String key = "test.min";
        long value = 1L;
        Map<String, Object> rules = Map.of("min", 1L);

        // WHEN
        ValidationResult result = strategy.validate(key, value, rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should enforce maximum boundary")
    void validate_valueAboveMax_returnsInvalid() {
        // GIVEN
        String key = "test.max";
        long value = 101L;
        Map<String, Object> rules = Map.of("max", 100L);

        // WHEN
        ValidationResult result = strategy.validate(key, value, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals("Value for test.max must be an integer less than or equal to 100",
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should accept value equal to maximum boundary")
    void validate_valueEqualToMax_accepts() {
        // GIVEN
        String key = "test.max";
        long value = 100L;
        Map<String, Object> rules = Map.of("max", 100L);

        // WHEN
        ValidationResult result = strategy.validate(key, value, rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should reject unsupported object type")
    void validate_unsupportedObjectType_returnsInvalid() {
        // GIVEN
        String key = "test.param";
        Object value = Boolean.TRUE;

        // WHEN
        ValidationResult result = strategy.validate(key, value, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("valuesOutsideTheRange")
    @DisplayName("validate should explain a value outside the range as an integer between min and max")
    void validate_valueOutsideTheRange_explainsTheRange(String key, Object value, long min, long max,
                                                        String expectedCode) {
        // GIVEN
        Map<String, Object> rules = Map.of("min", min, "max", max);

        // WHEN
        ValidationResult result = strategy.validate(key, value, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(expectedCode, result.getErrors().get(0).getCode());
        assertEquals("Value for " + key + " must be an integer between " + min + " and " + max,
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should explain a decimal with a lower bound only as an integer from that bound")
    void validate_decimalWithMinOnly_explainsTheLowerBound() {
        // GIVEN
        Map<String, Object> rules = Map.of("min", 1L);

        // WHEN
        ValidationResult result = strategy.validate("test.min", 2.5, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.NOT_WHOLE_NUMBER, result.getErrors().get(0).getCode());
        assertEquals("Value for test.min must be an integer greater than or equal to 1",
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject text for a numeric parameter and say which type came")
    void validate_textForNumericParameter_saysTheTypeReceived() {
        // GIVEN
        Map<String, Object> rules = Map.of("min", 0L, "max", 100L);

        // WHEN
        ValidationResult result = strategy.validate("PAR-10", "25", rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertEquals("Value for PAR-10 must be an integer number, got: String",
                result.getErrors().get(0).getMessage());
    }

    private static Stream<Arguments> valuesOutsideTheRange() {
        long percentMin = 0L;
        String range = ValidationErrorCode.OUT_OF_RANGE;
        String notWhole = ValidationErrorCode.NOT_WHOLE_NUMBER;
        long intMax = Integer.MAX_VALUE;
        return Stream.of(
                // Percentages (PAR-04, PAR-05, PAR-10, PAR-11, PAR-19)
                Arguments.of("PAR-04", -1, percentMin, 100L, range),
                Arguments.of("PAR-04", 101, percentMin, 100L, range),
                Arguments.of("PAR-04", -0.01, percentMin, 100L, notWhole),
                Arguments.of("PAR-04", 100.01, percentMin, 100L, notWhole),
                Arguments.of("PAR-04", 15.5, percentMin, 100L, notWhole),
                Arguments.of("PAR-19", 50.5, percentMin, 100L, notWhole),
                // Positive integers (PAR-06, PAR-08, PAR-13, PAR-16, PAR-17, PAR-18, PAR-24)
                Arguments.of("PAR-13", 0, 1L, intMax, range),
                Arguments.of("PAR-08", -3, 1L, intMax, range),
                Arguments.of("PAR-18", 2147483648L, 1L, intMax, range),
                Arguments.of("PAR-13", 2.5, 1L, intMax, notWhole),
                // Windows and limits (PAR-20, PAR-22, PAR-23)
                Arguments.of("PAR-20", 0, 1L, 168L, range),
                Arguments.of("PAR-20", 169, 1L, 168L, range),
                Arguments.of("PAR-20", 12.5, 1L, 168L, notWhole),
                Arguments.of("PAR-22", 0, 1L, 20L, range),
                Arguments.of("PAR-22", 21, 1L, 20L, range),
                Arguments.of("PAR-23", 0, 1L, 120L, range),
                Arguments.of("PAR-23", 121, 1L, 120L, range));
    }
}


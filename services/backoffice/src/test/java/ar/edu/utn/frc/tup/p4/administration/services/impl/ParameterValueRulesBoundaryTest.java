package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Equivalence partitions and boundary values of PAR-14 (Golden Set tolerance read by T07)
 * and PAR-12 (lives read by T08), task 07-T4 (#4523). The shapes come from Skill Hub:
 * {@code {"average", "dimension"}} with 0 < average <= dimension <= 100, and
 * {@code {"initial_lives", "max_lives"}} integers with 0 <= initial_lives <= max_lives.
 */
@Tag("unit")
@DisplayName("PAR-14 and PAR-12 rule boundaries")
class ParameterValueRulesBoundaryTest {

    private static final String PAR14_RANGE = "Value for PAR-14 must satisfy 0 < average <= dimension <= 100";
    private static final String PAR12_RANGE = "Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10 (integers)";

    private static void assertRejected(String key, Object value, String expectedMessage) {
        InvalidParameterValueException ex = assertThrows(InvalidParameterValueException.class,
                () -> ParameterRulesByKey.validate(key, value));
        assertEquals(expectedMessage, ex.getMessage());
    }

    private static Map<String, Object> tolerance(Object average, Object dimension) {
        Map<String, Object> value = new HashMap<>();
        value.put("average", average);
        value.put("dimension", dimension);
        return value;
    }

    private static Map<String, Object> lives(Object initialLives, Object maxLives) {
        Map<String, Object> value = new HashMap<>();
        value.put("initial_lives", initialLives);
        value.put("max_lives", maxLives);
        return value;
    }

    static Stream<Arguments> validTolerances() {
        return Stream.of(
                Arguments.of("average equal to dimension", tolerance(10, 10)),
                Arguments.of("both at the upper bound 100", tolerance(100, 100)),
                Arguments.of("smallest positive average", tolerance(0.01, 1)),
                Arguments.of("decimal values", tolerance(2.5, 7.5)),
                Arguments.of("dimension at 100, small average", tolerance(1, 100)));
    }

    static Stream<Arguments> outOfRangeTolerances() {
        return Stream.of(
                Arguments.of("average just above dimension", tolerance(10.01, 10)),
                Arguments.of("dimension just above 100", tolerance(5, 100.01)),
                Arguments.of("both above 100", tolerance(100.5, 100.5)),
                Arguments.of("average zero", tolerance(0, 10)),
                Arguments.of("negative average", tolerance(-1, 10)),
                Arguments.of("dimension zero", tolerance(0, 0)),
                Arguments.of("negative dimension", tolerance(-5, -1)));
    }

    static Stream<Arguments> validLives() {
        return Stream.of(
                Arguments.of("no lives at all", lives(0, 0)),
                Arguments.of("start full", lives(3, 3)),
                Arguments.of("start empty", lives(0, 5)),
                Arguments.of("integers written as decimals", lives(2.0, 3.0)),
                Arguments.of("boundary at ten", lives(10, 10)));
    }

    static Stream<Arguments> outOfRangeLives() {
        return Stream.of(
                Arguments.of("initial one above max", lives(4, 3)),
                Arguments.of("negative max", lives(0, -1)),
                Arguments.of("negative initial", lives(-1, 0)),
                Arguments.of("decimal max", lives(1, 3.5)),
                Arguments.of("decimal initial", lives(0.5, 3)),
                Arguments.of("max lives above 10", lives(3, 11)),
                Arguments.of("initial and max above 10", lives(11, 11)),
                Arguments.of("large capacity above 10", lives(99, 100)));
    }

    @ParameterizedTest(name = "PAR-14 accepts {0}")
    @MethodSource("validTolerances")
    @DisplayName("PAR-14 accepts every value inside 0 < average <= dimension <= 100")
    void validate_par14InsideRange_isAccepted(String partition, Map<String, Object> value) {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-14", value), partition);
    }

    @ParameterizedTest(name = "PAR-14 rejects {0}")
    @MethodSource("outOfRangeTolerances")
    @DisplayName("PAR-14 rejects every value just outside the range, naming it")
    void validate_par14OutsideRange_isRejected(String partition, Map<String, Object> value) {
        // WHEN / THEN
        assertRejected("PAR-14", value, PAR14_RANGE);
    }

    @Test
    @DisplayName("PAR-14 with the old promedio key is rejected: T07 reads average")
    void validate_par14OldPromedioKey_isRejected() {
        // GIVEN
        Map<String, Object> legacy = Map.of("promedio", 5, "dimension", 10);

        // WHEN / THEN
        assertRejected("PAR-14", legacy, "Value for PAR-14 is missing field 'average'");
    }

    @Test
    @DisplayName("PAR-14 without dimension is rejected naming the field")
    void validate_par14MissingDimension_isRejected() {
        // GIVEN
        Map<String, Object> value = Map.of("average", 5);

        // WHEN / THEN
        assertRejected("PAR-14", value, "Value for PAR-14 is missing field 'dimension'");
    }

    @Test
    @DisplayName("PAR-14 with a null field is rejected as non-numeric")
    void validate_par14NullField_isRejected() {
        // GIVEN
        Map<String, Object> value = tolerance(null, 10);

        // WHEN / THEN
        assertRejected("PAR-14", value, "Value fields for PAR-14 must be numeric");
    }

    @Test
    @DisplayName("PAR-14 as an empty object, a list or a plain number is rejected")
    void validate_par14NotAnObject_isRejected() {
        // GIVEN
        String expected = "Value format for PAR-14 must be a non-empty JSON object";

        // WHEN / THEN
        assertRejected("PAR-14", Map.of(), expected);
        assertRejected("PAR-14", List.of(5, 10), expected);
        assertRejected("PAR-14", 5, expected);
    }

    @ParameterizedTest(name = "PAR-12 accepts {0}")
    @MethodSource("validLives")
    @DisplayName("PAR-12 accepts integers with 0 <= initial_lives <= max_lives")
    void validate_par12InsideRange_isAccepted(String partition, Map<String, Object> value) {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-12", value), partition);
    }

    @ParameterizedTest(name = "PAR-12 rejects {0}")
    @MethodSource("outOfRangeLives")
    @DisplayName("PAR-12 rejects every value just outside the range, naming it")
    void validate_par12OutsideRange_isRejected(String partition, Map<String, Object> value) {
        // WHEN / THEN
        assertRejected("PAR-12", value, PAR12_RANGE);
    }

    @Test
    @DisplayName("PAR-12 without initial_lives is rejected naming the field")
    void validate_par12MissingInitialLives_isRejected() {
        // GIVEN
        Map<String, Object> value = Map.of("max_lives", 3);

        // WHEN / THEN
        assertRejected("PAR-12", value, "Value for PAR-12 is missing field 'initial_lives'");
    }

    @Test
    @DisplayName("PAR-12 with a text field is rejected as non-numeric")
    void validate_par12TextField_isRejected() {
        // GIVEN
        Map<String, Object> value = lives("3", 3);

        // WHEN / THEN
        assertRejected("PAR-12", value, "Value fields for PAR-12 must be numeric");
    }

    @Test
    @DisplayName("PAR-12 as an empty object is rejected")
    void validate_par12EmptyObject_isRejected() {
        // WHEN / THEN
        assertRejected("PAR-12", Map.of(), "Value format for PAR-12 must be a non-empty JSON object");
    }
}

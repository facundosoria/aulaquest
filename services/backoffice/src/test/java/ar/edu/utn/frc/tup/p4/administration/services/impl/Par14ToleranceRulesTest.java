package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks the PAR-14 tolerance rule extracted to {@link Par14ToleranceRules} (US-01 CA4).
 */
@Tag("unit")
@DisplayName("Par14ToleranceRules")
class Par14ToleranceRulesTest {

    @Test
    @DisplayName("valid average and dimension are accepted")
    void validate_validAverageAndDimension_doesNotThrow() {
        // WHEN the tolerance rule is applied to a valid value

        // THEN it does not throw
        assertDoesNotThrow(() -> Par14ToleranceRules.validate("PAR-14", Map.of("average", 5, "dimension", 10)));
    }

    @Test
    @DisplayName("the upper boundary average == dimension == 100 is accepted")
    void validate_boundaryAverageEqualsDimensionEqualsMax_isAccepted() {
        // WHEN the tolerance rule is applied to the upper boundary

        // THEN it does not throw
        assertDoesNotThrow(() -> Par14ToleranceRules.validate("PAR-14", Map.of("average", 100, "dimension", 100)));
    }

    @Test
    @DisplayName("a missing field is reported")
    void validate_missingField_throwsMissingFieldMessage() {
        // GIVEN a value without the average field
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> Par14ToleranceRules.validate("PAR-14", Map.of("dimension", 10)));

        // THEN the missing field is reported
        assertEquals("Value for PAR-14 is missing field 'average'", exception.getMessage());
    }

    @Test
    @DisplayName("a non-numeric field is reported")
    void validate_nonNumericField_throwsNumericMessage() {
        // GIVEN a value with a non-numeric average
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> Par14ToleranceRules.validate("PAR-14", Map.of("average", "5", "dimension", 10)));

        // THEN the non-numeric field is reported
        assertEquals("Value fields for PAR-14 must be numeric", exception.getMessage());
    }

    @ParameterizedTest
    @MethodSource("invalidRanges")
    @DisplayName("an out-of-range tolerance is rejected")
    void validate_outOfRangeValue_throwsRangeMessage(Map<String, Integer> value) {
        // GIVEN a value outside the Skill Hub range
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> Par14ToleranceRules.validate("PAR-14", value));

        // THEN the range violation is reported
        assertEquals("Value for PAR-14 must satisfy 0 < average <= dimension <= 100", exception.getMessage());
    }

    /**
     * Values that break the {@code 0 < average <= dimension <= 100} contract.
     *
     * @return the invalid tolerance values
     */
    static Stream<Arguments> invalidRanges() {
        return Stream.of(
                Arguments.of(Map.of("average", 5, "dimension", 3)),
                Arguments.of(Map.of("average", 0, "dimension", 10)),
                Arguments.of(Map.of("average", 5, "dimension", 101)));
    }
}
package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks the PAR-03 coins and PAR-07 prices rule: a non-empty object of whole
 * numbers between 0 and the Java int limit, reached through ParameterRulesByKey.
 */
@Tag("unit")
@DisplayName("CatalogAmountRules - PAR-03 coins and PAR-07 prices")
class CatalogAmountRulesTest {

    /** Message for a field out of range or with decimals. */
    private static final String RANGE = " must hold integer fields between 0 and 2147483647";

    /**
     * Values that break the rule, with the message they must produce.
     *
     * @return key, value and expected message
     */
    static Stream<Arguments> rejectedValues() {
        return Stream.of(
                Arguments.of("PAR-07", Map.of("avatarBorder", "300"), "Value fields for PAR-07 must be numeric"),
                Arguments.of("PAR-07", Map.of("avatarBorder", 2.5), "Value for PAR-07" + RANGE),
                Arguments.of("PAR-07", Map.of("avatarBorder", -5), "Value for PAR-07" + RANGE),
                Arguments.of("PAR-07", Map.of("avatarBorder", 2_147_483_648L), "Value for PAR-07" + RANGE),
                Arguments.of("PAR-07", Map.of("avatarBorder", Map.of("price", 1)),
                        "Value fields for PAR-07 must be numeric"),
                Arguments.of("PAR-03", Map.of(), "Value format for PAR-03 must be a non-empty JSON object"),
                Arguments.of("PAR-03", List.of(100, 50), "Value format for PAR-03 must be a non-empty JSON object"),
                Arguments.of("PAR-03", 100, "Value format for PAR-03 must be a non-empty JSON object"));
    }

    @ParameterizedTest(name = "{0} rejects {1}")
    @MethodSource("rejectedValues")
    @DisplayName("Text, decimals, negatives, values above int, nested objects and non-objects are rejected with 400")
    void validate_invalidAmounts_rejected(String key, Object value, String expected) {
        // GIVEN the value of the source

        // WHEN
        InvalidParameterValueException error = assertThrows(InvalidParameterValueException.class,
                () -> ParameterRulesByKey.validate(key, value));

        // THEN
        assertEquals(expected, error.getMessage());
    }

    @ParameterizedTest(name = "{0} accepts its seed")
    @ValueSource(strings = {"PAR-03", "PAR-07"})
    @DisplayName("The seeds and the limits 0 and Integer.MAX_VALUE are accepted")
    void validate_wholeAmounts_accepted(String key) {
        // GIVEN
        Map<String, Object> value = Map.of("first", 0, "second", 150L, "third", Integer.MAX_VALUE);

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate(key, value));
    }

    @Test
    @DisplayName("A price sent as 150.0 passes once normalized and is stored as 150")
    void normalizeThenValidate_wholeDecimalPrice_accepted() {
        // GIVEN
        Object normalized = ParameterValueRules.normalize("PAR-07", Map.of("avatarBorder", 150.0));

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-07", normalized));
        assertEquals(150L, ((Map<?, ?>) normalized).get("avatarBorder"));
    }
}

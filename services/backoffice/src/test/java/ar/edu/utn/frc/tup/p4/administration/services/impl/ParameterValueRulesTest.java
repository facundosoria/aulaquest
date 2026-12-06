package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks the value rules extracted from GlobalParameterServiceImpl (US-01 CA4).
 * Every rejection asserts the exact message, which must stay the same as
 * before the extraction.
 */
@Tag("unit")
@DisplayName("ParameterValueRules")
class ParameterValueRulesTest {

    @Test
    @DisplayName("normalizes whole numeric values for dynamic integer definitions")
    void normalize_dynamicInteger_convertsWholeDecimalToLong() {
        // GIVEN
        Object value = new BigDecimal("250.0");

        // WHEN
        Object normalized = ParameterValueRules.normalize("t10.limit", "INTEGER", value);

        // THEN
        assertEquals(250L, normalized);
    }

    /**
     * Runs the call and asserts it fails with exactly this message.
     *
     * @param expectedMessage message the rule must produce
     * @param call validation that must fail
     */
    private static void assertRejected(String expectedMessage, Executable call) {
        InvalidParameterValueException ex = assertThrows(InvalidParameterValueException.class, call);
        assertEquals(expectedMessage, ex.getMessage());
    }

    /**
     * Asserts the rule accepts the value, or rejects it with exactly this message.
     *
     * @param expectedMessage message the rule must produce; null means it must be accepted
     * @param call validation under test
     */
    private static void assertOutcome(String expectedMessage, Executable call) {
        if (expectedMessage == null) {
            assertDoesNotThrow(call);
        } else {
            assertRejected(expectedMessage, call);
        }
    }

    @Test
    @DisplayName("The level curve accepts a list or map of ten levels")
    void validate_levelCurve_acceptsTenLevelsAsListOrMap() {
        // GIVEN
        List<Integer> list = List.of(0, 100, 200, 300, 400, 500, 600, 700, 800, 900);
        Map<String, Integer> map = new HashMap<>();
        for (int level = 1; level <= 10; level++) {
            map.put("level" + level, (level - 1) * 100);
        }

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", list));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", map));
    }

    @Test
    @DisplayName("The level curve rejects an empty list or map and any other shape")
    void validate_levelCurve_rejectsEmptyOrOtherShapes() {
        // GIVEN
        String empty = "Level curve (PAR-09) cannot be empty";

        // WHEN / THEN
        assertRejected(empty, () -> ParameterRulesByKey.validate("PAR-09", List.of()));
        assertRejected(empty, () -> ParameterRulesByKey.validate("PAR-09", Map.of()));
        assertRejected("Level curve (PAR-09) format must be an array or map of levels",
                () -> ParameterRulesByKey.validate("PAR-09", "flat"));
    }

    @Test
    @DisplayName("A composite parameter needs a non-empty JSON object")
    void validate_mapStructure_needsNonEmptyObject() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-01", Map.of("easy", 100, "medium", 250, "hard", 500)));
        assertRejected("Value structure for PAR-01 cannot be empty",
                () -> ParameterRulesByKey.validate("PAR-01", Map.of()));
        assertRejected("Value format for PAR-01 must be a valid JSON object or map",
                () -> ParameterRulesByKey.validate("PAR-01", List.of(1)));
    }

    @Test
    @DisplayName("PAR-14 tolerance accepts valid average and dimension (Skill Hub)")
    void validate_par14_acceptsValidAverageDimension() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-14", Map.of("average", 5, "dimension", 10)));
    }

    @Test
    @DisplayName("PAR-14 rejects the old promedio key, missing or non-numeric fields, and average > dimension")
    void validate_par14_rejectsInvalidTolerance() {
        // GIVEN
        String expected = "Value for PAR-14 must satisfy 0 < average <= dimension <= 100";

        // WHEN / THEN
        assertRejected("Value for PAR-14 is missing field 'average'",
                () -> ParameterRulesByKey.validate("PAR-14", Map.of("dimension", 10)));
        assertRejected("Value fields for PAR-14 must be numeric",
                () -> ParameterRulesByKey.validate("PAR-14", Map.of("average", "5", "dimension", 10)));
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-14", Map.of("average", 5, "dimension", 3)));
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-14", Map.of("average", 0, "dimension", 10)));
    }

    @Test
    @DisplayName("PAR-12 lives accepts initial_lives <= max_lives, including zero and the int boundary (Skill Hub)")
    void validate_par12_acceptsValidLives() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", 3, "max_lives", 3)));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", 0, "max_lives", 5)));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-12",
                Map.of("initial_lives", 0, "max_lives", 10)));
    }

    @Test
    @DisplayName("PAR-12 lives rejects invalid values (negative, initial > max, max > 10, non-integer, int overflow)")
    void validate_par12_rejectsInvalidLives() {
        // GIVEN
        String expected = "Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10 (integers)";

        // WHEN / THEN
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", -1, "max_lives", 3)));
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", 4, "max_lives", 3)));
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", 2.5, "max_lives", 3)));
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", 0, "max_lives", 11)));
        assertRejected(expected, () -> ParameterRulesByKey.validate("PAR-12",
                Map.of("initial_lives", 0, "max_lives", Integer.MAX_VALUE + 1L)));
        assertRejected("Value for PAR-12 is missing field 'max_lives'",
                () -> ParameterRulesByKey.validate("PAR-12", Map.of("initial_lives", 3)));
    }

    @ParameterizedTest(name = "StructureRules {0} on {1} -> {2}")
    @MethodSource("structureBoundaryCases")
    @DisplayName("StructureRules enforces list, map and shape boundaries when invoked directly")
    void structureRules_boundaries_areEnforced(String key, Object value, String expectedMessage) {
        // WHEN / THEN
        assertOutcome(expectedMessage, () -> ParameterRulesByKey.validate(key, value));
    }

    private static Stream<Arguments> structureBoundaryCases() {
        return Stream.of(
                Arguments.of("PAR-09", List.of(0, 100, 200, 300, 400, 500, 600, 700, 800, 900), null),
                Arguments.of("PAR-09", Map.of("level", 1), "Level curve (PAR-09) level key level must end with the level number, e.g. level_1"),
                Arguments.of("PAR-09", List.of(), "Level curve (PAR-09) cannot be empty"),
                Arguments.of("PAR-09", Map.of(), "Level curve (PAR-09) cannot be empty"),
                Arguments.of("PAR-09", "flat", "Level curve (PAR-09) format must be an array or map of levels"),
                Arguments.of("PAR-01", Map.of("easy", 1, "medium", 2, "hard", 3), null),
                Arguments.of("PAR-01", Map.of(), "Value structure for PAR-01 cannot be empty"),
                Arguments.of("PAR-01", 1, "Value format for PAR-01 must be a valid JSON object or map"));
    }

    @Test
    @DisplayName("ValueRulesSupport rejects a null, empty or non-map snapshot")
    void valueRulesSupport_requireObjectOfNumbersInvalidShape_throwsFormatMessage() {
        // GIVEN the shared expected message
        String expected = "Value format for PAR-12 must be a non-empty JSON object";

        // WHEN / THEN a null, an empty map and a list are all rejected
        assertRejected(expected, () -> ValueRulesSupport.requireObjectOfNumbers("PAR-12", null));
        assertRejected(expected, () -> ValueRulesSupport.requireObjectOfNumbers("PAR-12", Map.of()));
        assertRejected(expected, () -> ValueRulesSupport.requireObjectOfNumbers("PAR-12", List.of(1)));
    }

    @Test
    @DisplayName("ValueRulesSupport rejects a snapshot whose key is not a String")
    void valueRulesSupport_nonStringKey_throwsStringKeyMessage() {
        // GIVEN a map keyed by a number
        Map<Object, Object> withNonStringKey = new HashMap<>();
        withNonStringKey.put(1, 2);

        // WHEN the fields are read
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> ValueRulesSupport.requireObjectOfNumbers("PAR-12", withNonStringKey));

        // THEN the key type is reported
        assertEquals("Value keys for PAR-12 must be strings", exception.getMessage());
    }

    @Test
    @DisplayName("ValueRulesSupport rejects a non-numeric field value")
    void valueRulesSupport_nonNumericField_throwsNumericFieldMessage() {
        // GIVEN a map with a text value
        Map<String, Object> value = new HashMap<>();
        value.put("initial_lives", "3");

        // WHEN the fields are read
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> ValueRulesSupport.requireObjectOfNumbers("PAR-12", value));

        // THEN the field type is reported
        assertEquals("Value fields for PAR-12 must be numeric", exception.getMessage());
    }

    @Test
    @DisplayName("ValueRulesSupport rejects a missing required field")
    void valueRulesSupport_requireFieldMissing_throwsMissingFieldMessage() {
        // GIVEN a field map without the requested field
        Map<String, Number> fields = Map.of("dimension", 10);

        // WHEN the average field is read
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class,
                () -> ValueRulesSupport.requireField("PAR-14", fields, "average"));

        // THEN the missing field is reported
        assertEquals("Value for PAR-14 is missing field 'average'", exception.getMessage());
    }

    @ParameterizedTest(name = "LivesRules on {0} -> {1}")
    @MethodSource("livesBoundaryCases")
    @DisplayName("LivesRules enforces the zero and max-10 boundaries when invoked directly")
    void livesRules_boundaries_areEnforced(Object value, String expectedMessage) {
        // WHEN / THEN
        assertOutcome(expectedMessage, () -> LivesRules.validate("PAR-12", value));
    }

    private static Stream<Arguments> livesBoundaryCases() {
        String expected = "Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10 (integers)";
        return Stream.of(
                Arguments.of(Map.of("initial_lives", 0, "max_lives", 10), null),
                Arguments.of(Map.of("initial_lives", 0, "max_lives", 11), expected),
                Arguments.of(Map.of("initial_lives", 0, "max_lives", (long) Integer.MAX_VALUE + 1), expected),
                Arguments.of(Map.of("initial_lives", (long) Integer.MAX_VALUE + 1,
                        "max_lives", (long) Integer.MAX_VALUE + 1), expected),
                Arguments.of(Map.of("initial_lives", -1, "max_lives", 10), expected),
                Arguments.of(Map.of("initial_lives", 0, "max_lives", -1), expected),
                Arguments.of(Map.of("initial_lives", 3.5, "max_lives", 4), expected),
                Arguments.of(Map.of("initial_lives", 0, "max_lives", 4.5), expected),
                Arguments.of(Map.of("initial_lives", 5, "max_lives", 4), expected));
    }

    @ParameterizedTest(name = "PAR-26 on {0} -> {1}")
    @MethodSource("emailDomainCases")
    @DisplayName("PAR-26 accepts a list of distinct lowercase email domains, empty means unrestricted, and rejects anything else")
    void validate_par26EmailDomains_isEnforced(Object value, String expectedMessage) {
        // WHEN / THEN
        assertOutcome(expectedMessage, () -> ParameterRulesByKey.validate("PAR-26", value));
    }

    private static Stream<Arguments> emailDomainCases() {
        String notAList = "Value for PAR-26 must be a list of email domains";
        String invalidSuffix = "' (lowercase, e.g. frc.utn.edu.ar)";
        String invalidPrefix = "Value for PAR-26 has an invalid email domain '";
        String longestLabel = "a".repeat(63);
        return Stream.of(
                Arguments.of(List.of("frc.utn.edu.ar"), null),
                Arguments.of(List.of("frc.utn.edu.ar", "utn.edu.ar", "sub-domain.utn.edu.ar"), null),
                Arguments.of(List.of(longestLabel + ".ar"), null),
                Arguments.of(List.of(), null),
                Arguments.of("frc.utn.edu.ar", notAList),
                Arguments.of(Map.of("domain", "frc.utn.edu.ar"), notAList),
                Arguments.of(List.of("FRC.utn.edu.ar"), invalidPrefix + "FRC.utn.edu.ar" + invalidSuffix),
                Arguments.of(List.of("usuario1@example.com"),
                        invalidPrefix + "usuario1@example.com" + invalidSuffix),
                Arguments.of(List.of("https://frc.utn.edu.ar"),
                        invalidPrefix + "https://frc.utn.edu.ar" + invalidSuffix),
                Arguments.of(List.of("frc.utn.edu.ar/"), invalidPrefix + "frc.utn.edu.ar/" + invalidSuffix),
                Arguments.of(List.of(" frc.utn.edu.ar"), invalidPrefix + " frc.utn.edu.ar" + invalidSuffix),
                Arguments.of(List.of("localhost"), invalidPrefix + "localhost" + invalidSuffix),
                Arguments.of(List.of("-utn.edu.ar"), invalidPrefix + "-utn.edu.ar" + invalidSuffix),
                Arguments.of(List.of("utn..edu.ar"), invalidPrefix + "utn..edu.ar" + invalidSuffix),
                Arguments.of(List.of(longestLabel + "a.ar"), invalidPrefix + longestLabel + "a.ar" + invalidSuffix),
                Arguments.of(List.of(""), invalidPrefix + invalidSuffix),
                Arguments.of(List.of(3), invalidPrefix + "3" + invalidSuffix),
                Arguments.of(List.of("frc.utn.edu.ar", "frc.utn.edu.ar"),
                        "Value for PAR-26 repeats the email domain 'frc.utn.edu.ar'"));
    }

    @Test
    @DisplayName("PAR-26 rejects a null element inside the list")
    void validate_par26NullElement_isRejected() {
        // GIVEN
        List<String> domains = new ArrayList<>();
        domains.add("frc.utn.edu.ar");
        domains.add(null);

        // WHEN / THEN
        assertRejected("Value for PAR-26 has an invalid email domain 'null' (lowercase, e.g. frc.utn.edu.ar)",
                () -> ParameterRulesByKey.validate("PAR-26", domains));
    }

    @Test
    @DisplayName("PAR-26 is not normalized: the list reaches the rule unchanged")
    void normalize_par26_returnsSameList() {
        // GIVEN
        List<String> domains = List.of("frc.utn.edu.ar");

        // WHEN / THEN
        assertEquals(domains, ParameterValueRules.normalize("PAR-26", domains));
    }

    @Test
    @DisplayName("PAR-27 is an INTEGER key: a whole decimal is written as an integer")
    void normalize_par27WholeDecimal_isWrittenAsInteger() {
        // GIVEN
        Object wholeDecimal = 5.0;

        // WHEN
        Object normalized = ParameterValueRules.normalize("PAR-27", "INTEGER", wholeDecimal);

        // THEN
        assertEquals(5L, normalized);
    }

    @Test
    @DisplayName("PAR-27 keeps a real fraction untouched so the range rule can reject it")
    void normalize_par27Fraction_isLeftUntouched() {
        // GIVEN
        Object fraction = 5.5;

        // WHEN
        Object normalized = ParameterValueRules.normalize("PAR-27", fraction);

        // THEN
        assertEquals(5.5, normalized);
    }

    @ParameterizedTest(name = "Par14ToleranceRules on {0} -> {1}")
    @MethodSource("par14BoundaryCases")
    @DisplayName("Par14ToleranceRules enforces the average and dimension boundaries when invoked directly")
    void par14ToleranceRules_boundaries_areEnforced(Object value, String expectedMessage) {
        // WHEN / THEN
        assertOutcome(expectedMessage, () -> Par14ToleranceRules.validate("PAR-14", value));
    }

    private static Stream<Arguments> par14BoundaryCases() {
        String expected = "Value for PAR-14 must satisfy 0 < average <= dimension <= 100";
        return Stream.of(
                Arguments.of(Map.of("average", 1, "dimension", 100), null),
                Arguments.of(Map.of("average", 5, "dimension", 0), expected),
                Arguments.of(Map.of("average", 5, "dimension", -1), expected),
                Arguments.of(Map.of("average", 0, "dimension", 0), expected),
                Arguments.of(Map.of("average", 100.5, "dimension", 100.5), expected),
                Arguments.of(Map.of("average", 101, "dimension", 101), expected));
    }
}

package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests of the PAR-12 reading: the same rule the Admin gets when saving it.
 */
@Tag("unit")
@DisplayName("LivesConfigValues")
class LivesConfigValuesTest {

    @Test
    @DisplayName("A valid PAR-12 becomes the capacity with the given source")
    void parse_validValue_returnsCapacityWithSource() {
        // GIVEN
        Map<String, Object> value = Map.of("initial_lives", 3, "max_lives", 5);

        // WHEN
        Optional<CohortLivesConfigDto> lives = LivesConfigValues.parse(value, LivesConfigSource.COHORT);

        // THEN
        assertTrue(lives.isPresent());
        assertEquals(3, lives.get().getInitialLives());
        assertEquals(5, lives.get().getMaxLives());
        assertEquals(LivesConfigSource.COHORT, lives.get().getSource());
    }

    @Test
    @DisplayName("Whole decimals are read as integers, as when the Admin saves them")
    void parse_wholeDecimals_returnsIntegers() {
        // GIVEN
        Map<String, Object> value = Map.of("initial_lives", 2.0, "max_lives", 4.0);

        // WHEN
        Optional<CohortLivesConfigDto> lives = LivesConfigValues.parse(value, LivesConfigSource.GLOBAL);

        // THEN
        assertTrue(lives.isPresent());
        assertEquals(2, lives.get().getInitialLives());
        assertEquals(4, lives.get().getMaxLives());
    }

    @Test
    @DisplayName("Other fields inside the value are ignored, so they never send the cohort to the global")
    void parse_extraFields_ignoresThem() {
        // GIVEN
        Map<String, Object> value = Map.of("initial_lives", 2, "max_lives", 4, "regen_minutes", "30",
                "note", Map.of("a", 1));

        // WHEN
        Optional<CohortLivesConfigDto> lives = LivesConfigValues.parse(value, LivesConfigSource.COHORT);

        // THEN
        assertTrue(lives.isPresent());
        assertEquals(2, lives.get().getInitialLives());
        assertEquals(4, lives.get().getMaxLives());
    }

    @Test
    @DisplayName("Zero lives and the integer maximum bound are inside the read rule")
    void parse_bounds_returnsCapacity() {
        // GIVEN
        Map<String, Object> value = Map.of("initial_lives", 0L, "max_lives", (long) Integer.MAX_VALUE);

        // WHEN
        Optional<CohortLivesConfigDto> lives = LivesConfigValues.parse(value, LivesConfigSource.GLOBAL);

        // THEN
        assertTrue(lives.isPresent());
        assertEquals(0, lives.get().getInitialLives());
        assertEquals(Integer.MAX_VALUE, lives.get().getMaxLives());
    }

    @Test
    @DisplayName("Historical cohort overrides with more than 10 lives are parsed and preserved")
    void parse_historicalCohortLivesAbove10_returnsCapacity() {
        // GIVEN
        Map<String, Object> value = Map.of("initial_lives", 3, "max_lives", 100);

        // WHEN
        Optional<CohortLivesConfigDto> lives = LivesConfigValues.parse(value, LivesConfigSource.COHORT);

        // THEN
        assertTrue(lives.isPresent());
        assertEquals(3, lives.get().getInitialLives());
        assertEquals(100, lives.get().getMaxLives());
        assertEquals(LivesConfigSource.COHORT, lives.get().getSource());
    }

    private static Map<String, Object> nullMaxLives() {
        Map<String, Object> value = new HashMap<>();
        value.put("initial_lives", 3);
        value.put("max_lives", null);
        return value;
    }

    static Stream<Arguments> invalidValues() {
        return Stream.of(
                Arguments.of("null", null),
                Arguments.of("a number", 3),
                Arguments.of("an empty object", Map.of()),
                Arguments.of("camelCase keys", Map.of("initialLives", 3, "maxLives", 3)),
                Arguments.of("max_lives missing", Map.of("initial_lives", 3)),
                Arguments.of("initial above max", Map.of("initial_lives", 5, "max_lives", 3)),
                Arguments.of("negative lives", Map.of("initial_lives", -1, "max_lives", 3)),
                Arguments.of("real decimals", Map.of("initial_lives", 2.5, "max_lives", 3)),
                Arguments.of("text values", Map.of("initial_lives", "3", "max_lives", "3")),
                Arguments.of("a list", List.of(3, 3)),
                Arguments.of("max_lives null", nullMaxLives()),
                Arguments.of("above the int bound", Map.of("initial_lives", 3, "max_lives", 3_000_000_000L)),
                Arguments.of("not a number", Map.of("initial_lives", Double.NaN, "max_lives", 3)),
                Arguments.of("infinite", Map.of("initial_lives", 3, "max_lives", Double.POSITIVE_INFINITY)));
    }

    @ParameterizedTest(name = "{0} is not a usable PAR-12")
    @MethodSource("invalidValues")
    @DisplayName("A value that breaks the PAR-12 rule is not used")
    void parse_invalidValue_returnsEmpty(String description, Object value) {
        // GIVEN / WHEN
        Optional<CohortLivesConfigDto> lives = LivesConfigValues.parse(value, LivesConfigSource.COHORT);

        // THEN
        assertTrue(lives.isEmpty(), description);
    }
}

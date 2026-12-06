package ar.edu.utn.frc.tup.p4.administration.services.strategies;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("StrategyValidationHelper Unit Tests")
class StrategyValidationHelperTest {

    @Test
    @DisplayName("asMap should convert various inputs to Map safely")
    void asMap_variousInputs_convertsCorrectly() {
        // GIVEN null
        Map<String, Object> fromNull = StrategyValidationHelper.asMap(null);
        assertNotNull(fromNull);
        assertTrue(fromNull.isEmpty());

        // GIVEN existing map
        Map<String, Object> inputMap = Map.of("min", 10, "max", 20);
        Map<String, Object> fromMap = StrategyValidationHelper.asMap(inputMap);
        assertEquals(inputMap, fromMap);

        // GIVEN non-map POJO or primitive
        Map<String, Object> fromPrimitive = StrategyValidationHelper.asMap("not-a-map");
        assertNotNull(fromPrimitive);
    }

    @Test
    @DisplayName("extractLong should handle numbers, string numbers and invalid values")
    void extractLong_variousInputs_handlesGracefully() {
        // GIVEN map with numeric types
        Map<String, Object> map = Map.of(
                "num", 42L,
                "intNum", 100,
                "strNum", "250",
                "invalid", "abc"
        );

        // WHEN / THEN
        assertEquals(Optional.of(42L), StrategyValidationHelper.extractLong(map, "num"));
        assertEquals(Optional.of(100L), StrategyValidationHelper.extractLong(map, "intNum"));
        assertEquals(Optional.of(250L), StrategyValidationHelper.extractLong(map, "strNum"));
        assertEquals(Optional.empty(), StrategyValidationHelper.extractLong(map, "invalid"));
        assertEquals(Optional.empty(), StrategyValidationHelper.extractLong(map, "absent"));
    }

    @Test
    @DisplayName("extractDouble should handle numbers, string numbers and invalid values")
    void extractDouble_variousInputs_handlesGracefully() {
        // GIVEN map with decimal types
        Map<String, Object> map = Map.of(
                "doubleVal", 3.14,
                "intVal", 5,
                "strVal", "99.9",
                "invalid", "xyz"
        );

        // WHEN / THEN
        assertEquals(Optional.of(3.14), StrategyValidationHelper.extractDouble(map, "doubleVal"));
        assertEquals(Optional.of(5.0), StrategyValidationHelper.extractDouble(map, "intVal"));
        assertEquals(Optional.of(99.9), StrategyValidationHelper.extractDouble(map, "strVal"));
        assertEquals(Optional.empty(), StrategyValidationHelper.extractDouble(map, "invalid"));
        assertEquals(Optional.empty(), StrategyValidationHelper.extractDouble(map, "absent"));
    }

    @Test
    @DisplayName("extractStringList should handle lists, non-lists and nulls")
    void extractStringList_variousInputs_handlesGracefully() {
        // GIVEN
        Map<String, Object> map = Map.of(
                "items", List.of("a", "b", "c"),
                "nonList", 123
        );

        // WHEN / THEN
        assertEquals(List.of("a", "b", "c"), StrategyValidationHelper.extractStringList(map, "items"));
        assertEquals(Collections.emptyList(), StrategyValidationHelper.extractStringList(map, "nonList"));
        assertEquals(Collections.emptyList(), StrategyValidationHelper.extractStringList(map, "absent"));
    }
}

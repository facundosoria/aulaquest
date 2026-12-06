package ar.edu.utn.frc.tup.p4.administration.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("unit")
@DisplayName("LevelCurveKeys Tests")
class LevelCurveKeysTest {

    @Test
    @DisplayName("reads the trailing digits of a level key")
    void readsTrailingDigits() {
        assertEquals(2, LevelCurveKeys.levelNumberOrNull("level_2"));
        assertEquals(10, LevelCurveKeys.levelNumberOrNull("nivel10"));
        assertEquals(7, LevelCurveKeys.levelNumberOrNull("7"));
        assertEquals(3, LevelCurveKeys.levelNumberOrNull("a1b3"));
    }

    @Test
    @DisplayName("returns null instead of failing for keys without a number")
    void nullWhenNoNumber() {
        assertNull(LevelCurveKeys.levelNumberOrNull("level"));
        assertNull(LevelCurveKeys.levelNumberOrNull("level_2x"));
        assertNull(LevelCurveKeys.levelNumberOrNull(""));
        assertNull(LevelCurveKeys.levelNumberOrNull(null));
        assertNull(LevelCurveKeys.levelNumberOrNull(5));
    }

    @Test
    @DisplayName("six digits is the limit, seven gives null")
    void digitLimit() {
        assertEquals(999999, LevelCurveKeys.levelNumberOrNull("level_999999"));
        assertNull(LevelCurveKeys.levelNumberOrNull("level_1000000"));
    }
}

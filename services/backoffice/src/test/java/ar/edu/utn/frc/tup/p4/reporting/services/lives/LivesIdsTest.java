package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("LivesIds Tests")
class LivesIdsTest {

    @ParameterizedTest
    @ValueSource(strings = {"CURS-A", "a_b-9", "123e4567-e89b-12d3-a456-426614174000"})
    @DisplayName("accepts letters, digits, dash and underscore")
    void acceptsSafeIds(String id) {
        assertTrue(LivesIds.isValid(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a b", "a.b", "a/b", "../x", "café", "a\n"})
    @DisplayName("rejects anything that could alter the T08 URL")
    void rejectsUnsafeIds(String id) {
        assertFalse(LivesIds.isValid(id));
    }

    @Test
    @DisplayName("rejects null and ids over 64 characters, accepts exactly 64")
    void lengthAndNull() {
        assertFalse(LivesIds.isValid(null));
        assertTrue(LivesIds.isValid("a".repeat(64)));
        assertFalse(LivesIds.isValid("a".repeat(65)));
    }

    @Test
    @DisplayName("a course id cannot be the ALL marker in any case")
    void courseRejectsAllMarker() {
        assertFalse(LivesIds.isValidCourse("ALL"));
        assertFalse(LivesIds.isValidCourse("all"));
        assertTrue(LivesIds.isValidCourse("ALLX"));
        assertFalse(LivesIds.isValidCourse(null));
    }
}

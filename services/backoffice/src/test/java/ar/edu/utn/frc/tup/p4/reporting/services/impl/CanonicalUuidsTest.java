package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("CanonicalUuids Tests")
class CanonicalUuidsTest {

    @Test
    @DisplayName("accepts a 36 character UUID in any letter case")
    void acceptsCanonical() {
        assertTrue(CanonicalUuids.isCanonical("123e4567-e89b-12d3-a456-426614174000"));
        assertTrue(CanonicalUuids.isCanonical("123E4567-E89B-12D3-A456-426614174000"));
    }

    @Test
    @DisplayName("rejects shortened forms that UUID.fromString would parse")
    void rejectsShortenedForms() {
        assertFalse(CanonicalUuids.isCanonical("1-1-1-1-1"));
    }

    @Test
    @DisplayName("rejects null, blank and arbitrary text")
    void rejectsGarbage() {
        assertFalse(CanonicalUuids.isCanonical(null));
        assertFalse(CanonicalUuids.isCanonical(""));
        assertFalse(CanonicalUuids.isCanonical("CURS-A"));
    }
}

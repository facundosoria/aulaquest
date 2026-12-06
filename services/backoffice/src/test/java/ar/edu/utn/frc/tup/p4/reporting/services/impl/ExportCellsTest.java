package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("unit")
@DisplayName("Unit tests for ExportCells")
class ExportCellsTest {

    private static final String UUID_A = "3f2b8c1e-9d4a-4e6b-8a7c-1b2d3e4f5a6b";
    private static final String UUID_B = "9B1DEB4D-3B7D-4BAD-9BDD-2B0D7B3DCB6D";

    @Test
    @DisplayName("redactIdentifiers replaces every UUID and keeps the rest of the text")
    void redactIdentifiers_withUuids_replacesEachOne() {
        // GIVEN / WHEN
        String result = ExportCells.redactIdentifiers("from " + UUID_A + " to " + UUID_B + "!");

        // THEN
        assertEquals("from [id] to [id]!", result);
    }

    @Test
    @DisplayName("redactIdentifiers leaves a text without UUID untouched")
    void redactIdentifiers_withoutUuid_returnsSameText() {
        // GIVEN / WHEN / THEN
        assertEquals("Initial seed", ExportCells.redactIdentifiers("Initial seed"));
    }

    @Test
    @DisplayName("redactIdentifiers turns null into an empty text")
    void redactIdentifiers_withNull_returnsEmpty() {
        // GIVEN / WHEN / THEN
        assertEquals("", ExportCells.redactIdentifiers(null));
    }
}

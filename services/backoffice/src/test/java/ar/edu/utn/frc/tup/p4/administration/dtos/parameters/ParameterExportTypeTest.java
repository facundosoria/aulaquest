package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for ParameterExportType")
class ParameterExportTypeTest {

    @ParameterizedTest(name = "[{0}] -> {1}")
    @CsvSource({"system,SYSTEM", "COURSE,COURSE", "' Course ',COURSE", "SyStEm,SYSTEM"})
    @DisplayName("parse reads the type ignoring case and surrounding blanks")
    void parse_nameInAnyCase_returnsTheType(String text, ParameterExportType expected) {
        // GIVEN / WHEN
        Optional<ParameterExportType> type = ParameterExportType.parse(text);

        // THEN
        assertEquals(Optional.of(expected), type);
    }

    @ParameterizedTest(name = "[{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "all", "json", "SYSTEM,COURSE"})
    @DisplayName("parse answers empty for a blank or unknown text")
    void parse_blankOrUnknown_returnsEmpty(String text) {
        // GIVEN / WHEN
        Optional<ParameterExportType> type = ParameterExportType.parse(text);

        // THEN
        assertTrue(type.isEmpty());
    }

    @Test
    @DisplayName("includes matches the classification of its own type and nothing else")
    void includes_classification_matchesOnlyItsOwnType() {
        // GIVEN / WHEN / THEN
        assertTrue(ParameterExportType.SYSTEM.includes("SYSTEM"));
        assertTrue(ParameterExportType.COURSE.includes("course"));
        assertFalse(ParameterExportType.SYSTEM.includes("COURSE"));
        assertFalse(ParameterExportType.COURSE.includes("SYSTEM"));
        assertFalse(ParameterExportType.SYSTEM.includes(null));
        assertFalse(ParameterExportType.COURSE.includes(""));
    }

    @Test
    @DisplayName("fileSlug is the name in lowercase")
    void fileSlug_eachType_isTheLowercaseName() {
        // GIVEN / WHEN / THEN
        assertEquals("system", ParameterExportType.SYSTEM.fileSlug());
        assertEquals("course", ParameterExportType.COURSE.fileSlug());
    }
}

package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Tests strict parsing of optional reporting course identifiers. */
@Tag("unit")
@DisplayName("Audit course identifiers")
class AuditCourseIdsTest {

    /** Verifies canonical UUIDs, including uppercase hexadecimal.
     * @param value textual course identifier
     */
    @ParameterizedTest
    @ValueSource(strings = {"1a2b3c4d-1111-2222-3333-444455556666",
            "1A2B3C4D-1111-2222-3333-444455556666",
            "00000000-0000-0000-0000-000000000000"})
    @DisplayName("Canonical UUID course identifiers are parsed")
    void parseOrNull_canonicalUuid_returnsUuid(String value) {
        // GIVEN
        UUID expected = UUID.fromString(value);
        // WHEN
        UUID actual = AuditCourseIds.parseOrNull(value);
        // THEN
        assertEquals(expected, actual);
    }

    /** Verifies missing, external and malformed identifiers.
     * @param value textual course identifier
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n", "course-42", "1-1-1-1-1",
            "1a2b3c4d-1111-2222-3333-44445555666g",
            "1a2b3c4d111122223333444455556666",
            " 1a2b3c4d-1111-2222-3333-444455556666 ",
            "1a2b3c4d-1111-2222-3333-444455556666-extra"})
    @DisplayName("Missing or non-canonical course identifiers return null")
    void parseOrNull_invalidText_returnsNull(String value) {
        // GIVEN / WHEN
        UUID actual = AuditCourseIds.parseOrNull(value);
        // THEN
        assertNull(actual);
    }
}

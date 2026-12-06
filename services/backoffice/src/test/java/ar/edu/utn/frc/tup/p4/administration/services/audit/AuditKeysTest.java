package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests the readable key formats shared by administrative auditors. */
@Tag("unit")
@DisplayName("Audit entity keys")
class AuditKeysTest {

    /** Identifier with a hexadecimal prefix containing letters. */
    private static final UUID ID = UUID.fromString("1a2b3c4d-1111-2222-3333-444455556666");

    /** Verifies the short identifier's length, case and leading zeroes. */
    @Test
    @DisplayName("Short identifiers preserve eight uppercase hex characters")
    void first8_uuid_returnsUppercasePrefix() {
        // GIVEN
        UUID zero = UUID.fromString("00000000-0000-0000-0000-000000000000");
        // WHEN
        String actual = AuditKeys.first8(ID);
        // THEN
        assertEquals("1A2B3C4D", actual);
        assertEquals("00000000", AuditKeys.first8(zero));
    }

    /** Verifies all design formats and the UUID-shape invariant. */
    @Test
    @DisplayName("Every entity key follows its design format and is not a UUID")
    void builders_validInputs_returnReadableNonUuidKeys() {
        // GIVEN
        List<String> expected = List.of("FAILURE_RATE", "FAILURE_RATE@course-42",
                "FAILURE_RATE@" + ID, "ALERT-1A2B3C4D", "MANUAL-1A2B3C4D",
                "credential/1A2B3C4D", "openai/Primary", "openai/evaluator@v1",
                "github", "CSAT");
        // WHEN
        List<String> actual = List.of(AuditKeys.threshold("FAILURE_RATE", null),
                AuditKeys.threshold("FAILURE_RATE", "course-42"),
                AuditKeys.threshold("FAILURE_RATE", ID.toString()),
                AuditKeys.alert(ID), AuditKeys.manualAlert(ID), AuditKeys.credential(ID),
                AuditKeys.credential("openai", "Primary"),
                AuditKeys.model("openai", "evaluator", "v1"),
                AuditKeys.gitIntegration(), AuditKeys.reportExport("CSAT"));
        // THEN
        assertEquals(expected, actual);
        actual.forEach(key -> assertNull(AuditCourseIds.parseOrNull(key), key));
    }

    /** Verifies optional course scope does not add a dangling delimiter.
     * @param courseId missing course identifier
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    @DisplayName("A missing course scope produces the global indicator key")
    void threshold_missingCourse_returnsIndicator(String courseId) {
        // GIVEN / WHEN
        String actual = AuditKeys.threshold("FAILURE_RATE", courseId);
        // THEN
        assertEquals("FAILURE_RATE", actual);
    }

    /** Verifies required textual components cannot be missing.
     * @param value invalid component
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    @DisplayName("Missing required key components fail fast")
    void builders_missingText_throwIllegalArgumentException(String value) {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.threshold(value, null));
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.reportExport(value));
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.credential(value, "Primary"));
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.credential("openai", value));
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.model(value, "model", "v1"));
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.model("openai", value, "v1"));
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.model("openai", "model", value));
    }

    /** Verifies UUIDs cannot be mistaken for labels in unprefixed formats. */
    @Test
    @DisplayName("Unprefixed formats reject UUID-shaped keys")
    void builders_uuidOnlyText_throwIllegalArgumentException() {
        // GIVEN
        String value = ID.toString();
        // WHEN
        IllegalArgumentException exportError = assertThrows(IllegalArgumentException.class,
                () -> AuditKeys.reportExport(value));
        // THEN
        assertEquals("The audit entity key must not be a UUID", exportError.getMessage());
        assertThrows(IllegalArgumentException.class, () -> AuditKeys.threshold(value, null));
    }

    /** Verifies absent IDs do not produce the literal text null. */
    @Test
    @DisplayName("ID-based key builders reject null identifiers")
    void builders_nullUuid_throwNullPointerException() {
        // GIVEN / WHEN
        NullPointerException error = assertThrows(NullPointerException.class,
                () -> AuditKeys.first8(null));
        // THEN
        assertNotNull(error.getMessage());
        assertThrows(NullPointerException.class, () -> AuditKeys.alert(null));
        assertThrows(NullPointerException.class, () -> AuditKeys.manualAlert(null));
        assertThrows(NullPointerException.class, () -> AuditKeys.credential(null));
    }

    /** Bounds keys longer than 100 chars while keeping distinct suffixes distinguishable. */
    @Test
    @DisplayName("Long entity keys stay within column limits without hash collisions")
    void builders_overMaxLength_boundDeterministicallyAndPreserveUniqueness() {
        // GIVEN
        String prefix = "x".repeat(AuditKeys.MAX_LENGTH);
        String exactBoundary = "y".repeat(AuditKeys.MAX_LENGTH);
        // WHEN
        String thresholdA = AuditKeys.threshold(prefix + "-one", "course");
        String thresholdB = AuditKeys.threshold(prefix + "-two", "course");
        String credential = AuditKeys.credential("openai", prefix + "-cred");
        String model = AuditKeys.model("anthropic", prefix, "2026-06");
        String export = AuditKeys.reportExport(prefix + "-export");
        // THEN
        assertEquals(exactBoundary, AuditKeys.threshold(exactBoundary, null));
        List<String> bounded = List.of(thresholdA, thresholdB, credential, model, export);
        bounded.forEach(key -> {
            assertEquals(AuditKeys.MAX_LENGTH, key.length(), key);
            assertTrue(key.matches(".*~[0-9a-f]{8}$"), key);
            assertNull(AuditCourseIds.parseOrNull(key), key);
        });
        assertNotEquals(thresholdA, thresholdB);
    }
}

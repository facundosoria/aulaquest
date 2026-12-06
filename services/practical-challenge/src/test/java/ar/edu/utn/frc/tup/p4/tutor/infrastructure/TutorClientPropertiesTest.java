package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Startup validation of the tutor HTTP boundary configuration. */
class TutorClientPropertiesTest {

    @Test
    void acceptsAValidConfiguration() {
        assertDoesNotThrow(() -> valid());
    }

    @Test
    void rejectsBlankTextFields() {
        assertThrows(IllegalArgumentException.class, () -> config("  ", "audience", "scope", 1L, 2L));
        assertThrows(IllegalArgumentException.class, () -> new TutorClientProperties("/tutor", " ", null,
                "audience", "scope", Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertThrows(IllegalArgumentException.class, () -> new TutorClientProperties("/tutor", null, null,
                "audience", "scope", Duration.ofSeconds(1), Duration.ofSeconds(2)));
        assertThrows(IllegalArgumentException.class, () -> config("/tutor", null, "scope", 1L, 2L));
        assertThrows(IllegalArgumentException.class, () -> config("/tutor", "audience", "  ", 1L, 2L));
    }

    @Test
    void rejectsNonPositiveTimeouts() {
        assertThrows(IllegalArgumentException.class, () -> config("/tutor", "audience", "scope", 0L, 2L));
        assertThrows(IllegalArgumentException.class, () -> config("/tutor", "audience", "scope", 1L, -1L));
    }

    private TutorClientProperties valid() {
        return config("/tutor", "audience", "scope", 2L, 10L);
    }

    private TutorClientProperties config(String interactionsPath, String audience, String scope,
            long connectSeconds, long readSeconds) {
        return new TutorClientProperties(interactionsPath, "/conversations", null, audience, scope,
                Duration.ofSeconds(connectSeconds), Duration.ofSeconds(readSeconds));
    }

    @Test
    void defaultsTheMaterialsPathAndKeepsAConfiguredOne() {
        assertEquals("/api/llm/tutor/materials", valid().materialsPath());
        assertEquals("/api/llm/tutor/materials", new TutorClientProperties("/tutor", "/conversations", " ",
                "audience", "scope", Duration.ofSeconds(1), Duration.ofSeconds(2)).materialsPath());
        assertEquals("/custom", new TutorClientProperties("/tutor", "/conversations", "/custom",
                "audience", "scope", Duration.ofSeconds(1), Duration.ofSeconds(2)).materialsPath());
    }
}

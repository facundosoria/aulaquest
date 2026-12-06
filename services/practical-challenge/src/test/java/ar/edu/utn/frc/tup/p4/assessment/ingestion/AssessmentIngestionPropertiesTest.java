package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Startup validation of the configurable CON-204 ingestion limits. */
class AssessmentIngestionPropertiesTest {

    @Test
    void acceptsTheCon204Defaults() {
        assertDoesNotThrow(() -> new AssessmentIngestionProperties(1_048_576L, 500, 262_144L));
    }

    @Test
    void rejectsNonPositiveLimits() {
        assertThrows(IllegalArgumentException.class,
                () -> new AssessmentIngestionProperties(0L, 500, 262_144L));
        assertThrows(IllegalArgumentException.class,
                () -> new AssessmentIngestionProperties(1_048_576L, 0, 262_144L));
        assertThrows(IllegalArgumentException.class,
                () -> new AssessmentIngestionProperties(1_048_576L, 500, 0L));
    }

    @Test
    void rejectsEventBytesAboveTheBatchBytes() {
        assertThrows(IllegalArgumentException.class,
                () -> new AssessmentIngestionProperties(1024L, 500, 2048L));
    }

    @Test
    void rejectsANonPositiveRateLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> new AssessmentIngestionProperties(1_048_576L, 500, 262_144L,
                        new AssessmentIngestionProperties.RateLimit(0, Duration.ofMinutes(1))));
        assertThrows(IllegalArgumentException.class,
                () -> new AssessmentIngestionProperties(1_048_576L, 500, 262_144L,
                        new AssessmentIngestionProperties.RateLimit(1, Duration.ZERO)));
    }
}

package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort.EnvironmentMode;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the unavailable adapter always reports UNKNOWN (SES-017, Q3).
 */
class UnavailableAttemptEnvironmentModeAdapterTest {

    private final UnavailableAttemptEnvironmentModeAdapter adapter = new UnavailableAttemptEnvironmentModeAdapter();

    @Test
    void returnsUnknownForAnyAttemptId() {
        EnvironmentMode mode = adapter.modeOf("attempt-123");

        assertEquals(EnvironmentMode.UNKNOWN, mode);
    }

    @Test
    void returnsUnknownForAnotherAttemptId() {
        EnvironmentMode mode = adapter.modeOf("attempt-456");

        assertEquals(EnvironmentMode.UNKNOWN, mode);
    }

    @Test
    void returnsUnknownForEmptyAttemptId() {
        EnvironmentMode mode = adapter.modeOf("");

        assertEquals(EnvironmentMode.UNKNOWN, mode);
    }
}

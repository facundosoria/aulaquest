package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
class AttemptFactTest {

    private static AttemptFact.AttemptFactBuilder mandatoryFields() {
        return AttemptFact.builder().courseId("c-1").studentId("u-1").occurredAt(Instant.parse("2026-09-15T14:00:00Z"));
    }

    @Test
    @DisplayName("constructor - course, student and instant are mandatory; the rest may be missing")
    void constructor_missingMandatoryField_throwsNullPointer() {
        // GIVEN / WHEN
        AttemptFact fact = mandatoryFields().build();

        // THEN
        assertNull(fact.challengeId());
        assertNull(fact.resolutionSeconds());
        assertNull(fact.xp());
        assertThrows(NullPointerException.class, () -> mandatoryFields().courseId(null).build());
        assertThrows(NullPointerException.class, () -> mandatoryFields().studentId(null).build());
        assertThrows(NullPointerException.class, () -> mandatoryFields().occurredAt(null).build());
    }
}

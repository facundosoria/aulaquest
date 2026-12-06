package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.services.StreakService.StreakView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-73, T-73.4: el chequeo {@code MAX_STREAK} de la insignia de racha.
 * Unitario, sin base: el servicio de racha queda simulado y se mira contra
 * qué se compara (la máxima del historial) y qué pasa sin umbral.
 */
@ExtendWith(MockitoExtension.class)
class BadgeCriteriaChecksTest {

    /** Racha del alumno, simulada. */
    @Mock
    private StreakService streaks;

    /** Chequeos por criterio, con la racha simulada. */
    @InjectMocks
    private BadgeCriteriaChecks checks;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @Test
    @DisplayName("MAX_STREAK: sin valor en la insignia no se consulta la racha y no otorga")
    void maxStreakWithoutValueDoesNotAward() {
        assertFalse(checks.hasMaxStreak(course, student, null));

        verifyNoInteractions(streaks);
    }

    @Test
    @DisplayName("MAX_STREAK: la máxima del historial alcanza el mínimo")
    void maxStreakReachesTheThreshold() {
        when(streaks.view(student, course)).thenReturn(new StreakView(0, 7));

        assertTrue(checks.hasMaxStreak(course, student, 7));
    }

    @Test
    @DisplayName("MAX_STREAK: la máxima del historial queda por debajo del mínimo")
    void maxStreakBelowTheThreshold() {
        when(streaks.view(student, course)).thenReturn(new StreakView(6, 6));

        assertFalse(checks.hasMaxStreak(course, student, 7));
    }

    @Test
    @DisplayName("MAX_STREAK: una racha cortada igual cuenta, porque manda la máxima")
    void maxStreakUsesTheHistoricalMax() {
        when(streaks.view(student, course)).thenReturn(new StreakView(0, 12));

        assertTrue(checks.hasMaxStreak(course, student, 7));
    }

    @Test
    @DisplayName("MAX_STREAK: la racha se pide del alumno y la cohorte del insignia")
    void maxStreakAsksForTheStudentOfTheCohort() {
        when(streaks.view(student, course)).thenReturn(new StreakView(0, 0));

        assertFalse(checks.hasMaxStreak(course, student, 1));
    }
}

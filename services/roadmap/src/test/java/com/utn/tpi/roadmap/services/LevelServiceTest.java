package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-38 (T-38.1): regla de nivel desde {@code total_xp} con la curva PAR-09.
 * Cubre debajo del umbral, umbral exacto y último nivel (CA1-CA3).
 */
@ExtendWith(MockitoExtension.class)
class LevelServiceTest {

    /** Curva de ejemplo de la HU: el nivel 2 arranca en 500. */
    private static final List<ParLevel> CURVE = List.of(
            new ParLevel(1, 0), new ParLevel(2, 500), new ParLevel(3, 1000));

    /** Matrícula activa con fallback, simulada. */
    @Mock
    private EnrollmentResolver enrollmentResolver;

    /** Parámetros efectivos de la cohorte, simulados. */
    @Mock
    private EffectiveCourseParameterService parameters;

    /** Ámbito real: en el curso, el XP es {@code total_xp} y no consulta repositorios. */
    @Spy
    private XpScopeService xpScopes = new XpScopeService(null, null);

    /** Servicio bajo prueba. */
    @InjectMocks
    private LevelService service;

    /** Cohorte del escenario. */
    private final UUID courseId = UUID.randomUUID();

    /** Alumno del escenario. */
    private final UUID studentId = UUID.randomUUID();

    /** CA1: con 450 XP y umbral en 500 ve nivel 1 y le faltan 50. */
    @Test
    @DisplayName("Debajo del umbral: nivel 1 y faltan 50 XP")
    void belowThreshold() {
        StudentLevel level = LevelService.resolve(450, CURVE);

        assertEquals(1, level.level());
        assertEquals(450, level.totalXp());
        assertEquals(0, level.currentLevelXp());
        assertEquals(500L, level.nextLevelXp());
        assertEquals(50L, level.xpToNextLevel());
        assertFalse(level.maxLevel());
    }

    /** CA2: con XP justo en el umbral ya ve el nivel nuevo. */
    @Test
    @DisplayName("Umbral exacto: sube de nivel")
    void exactThreshold() {
        StudentLevel level = LevelService.resolve(500, CURVE);

        assertEquals(2, level.level());
        assertEquals(500, level.currentLevelXp());
        assertEquals(1000L, level.nextLevelXp());
        assertEquals(500L, level.xpToNextLevel());
    }

    /** CA3: en el último nivel no hay siguiente y se marca nivel máximo. */
    @Test
    @DisplayName("Último nivel: nivel máximo sin siguiente")
    void maxLevel() {
        StudentLevel level = LevelService.resolve(5000, CURVE);

        assertEquals(3, level.level());
        assertTrue(level.maxLevel());
        assertNull(level.nextLevelXp());
        assertNull(level.xpToNextLevel());
    }

    /** Un alumno recién inscripto (0 XP) está en el nivel 1. */
    @Test
    @DisplayName("Sin XP: nivel 1")
    void zeroXp() {
        StudentLevel level = LevelService.resolve(0, CURVE);

        assertEquals(1, level.level());
        assertEquals(500L, level.xpToNextLevel());
    }

    /** Curva de un solo nivel: cualquier alumno está en el máximo. */
    @Test
    @DisplayName("Curva de un nivel: siempre nivel máximo")
    void singleLevelCurve() {
        StudentLevel level = LevelService.resolve(0, List.of(new ParLevel(1, 0)));

        assertEquals(1, level.level());
        assertTrue(level.maxLevel());
    }

    /** Lee el XP de la inscripción activa y la curva de Backoffice. */
    @Test
    @DisplayName("levelOf usa total_xp del alumno y la curva PAR-09")
    void levelOfEnrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setTotalXp(450);
        when(enrollmentResolver.requireEnrolled(courseId, studentId)).thenReturn(state);
        when(parameters.levelCurve(courseId)).thenReturn(CURVE);

        StudentLevel level = service.levelOf(courseId, studentId);

        assertEquals(1, level.level());
        assertEquals(50L, level.xpToNextLevel());
    }

    /** Sin inscripción: 403 sin consultar a Backoffice. */
    @Test
    @DisplayName("levelOf de un alumno no inscripto da 403")
    void levelOfNotEnrolled() {
        when(enrollmentResolver.requireEnrolled(courseId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseId));

        ApiException ex = assertThrows(ApiException.class, () -> service.levelOf(courseId, studentId));

        assertEquals(HttpStatus.FORBIDDEN.value(), ex.getStatusCode().value());
        verifyNoInteractions(parameters);
    }

    /** Inscripción dada de baja: igual que no inscripto. */
    @Test
    @DisplayName("levelOf de un alumno inactivo da 403")
    void levelOfInactive() {
        when(enrollmentResolver.requireEnrolled(courseId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseId));

        assertThrows(ApiException.class, () -> service.levelOf(courseId, studentId));
    }
}

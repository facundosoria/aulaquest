package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-48 (T9): matrícula activa con fallback pull contra Courses. Si el alumno no
 * figura localmente, se reconcilia por lote; si Courses no lo reporta, no queda
 * matriculado; si Courses no responde, sube 503 (nunca not_enrolled).
 */
@ExtendWith(MockitoExtension.class)
class EnrollmentResolverTest {

    /** Estado de estudiantes por cohorte, simulado. */
    @Mock
    private StudentCourseRepository studentCourses;

    /** Reconciliación de matrículas, simulada. */
    @Mock
    private CourseCohortSyncService enrollments;

    /** Resolver bajo prueba. */
    @InjectMocks
    private EnrollmentResolver resolver;

    /** Cohorte del escenario. */
    private final UUID courseCohortId = UUID.randomUUID();

    /** Alumno del escenario. */
    private final UUID studentId = UUID.randomUUID();

    /**
     * Matrícula local activa: no se consulta Courses.
     */
    @Test
    @DisplayName("con matrícula local activa no se consulta Courses")
    void localActiveEnrollmentIsReturned() {
        when(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId))
                .thenReturn(Optional.of(active(true)));

        assertTrue(resolver.ensureEnrolled(courseCohortId, studentId));
        verifyNoInteractions(enrollments);
    }

    /**
     * Sin matrícula local pero Courses la reporta: se trae por lote.
     */
    @Test
    @DisplayName("sin matrícula local, Courses la reporta: se trae por lote")
    void missingLocallyIsPulledFromCourses() {
        when(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId))
                .thenReturn(Optional.empty(), Optional.of(active(true)));
        when(enrollments.pullCohortEnrollments(courseCohortId, studentId)).thenReturn(Set.of(studentId));

        assertTrue(resolver.ensureEnrolled(courseCohortId, studentId));
        verify(enrollments).pullCohortEnrollments(courseCohortId, studentId);
    }

    /**
     * Sin matrícula local y Courses no la reporta: sigue no matriculado.
     */
    @Test
    @DisplayName("sin matrícula local y Courses no la reporta: no matriculado")
    void notReportedByCoursesStaysUnenrolled() {
        when(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId))
                .thenReturn(Optional.empty());
        when(enrollments.pullCohortEnrollments(courseCohortId, studentId)).thenReturn(Set.of(UUID.randomUUID()));

        assertFalse(resolver.ensureEnrolled(courseCohortId, studentId));

        ApiException ex = assertThrows(ApiException.class,
                () -> resolver.requireEnrolled(courseCohortId, studentId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    /**
     * Courses no responde: se propaga 503 y no se asume no matriculado.
     */
    @Test
    @DisplayName("Courses no responde: 503, nunca not_enrolled")
    void coursesOutagePropagates() {
        when(studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId))
                .thenReturn(Optional.empty());
        when(enrollments.pullCohortEnrollments(any(), any()))
                .thenThrow(new ParticipantsUnavailableException(new IllegalStateException("caída")));

        assertThrows(ParticipantsUnavailableException.class,
                () -> resolver.requireEnrolled(courseCohortId, studentId));
        verify(studentCourses, never()).save(any());
    }

    private StudentCourseEntity active(boolean isActive) {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(courseCohortId);
        entity.setStudentId(studentId);
        entity.setActive(isActive);
        return entity;
    }
}

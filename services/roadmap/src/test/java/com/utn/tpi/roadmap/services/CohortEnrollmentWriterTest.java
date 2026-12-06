package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Escritura de las matrículas ya leídas de Courses: activa las filas existentes,
 * crea las que faltan con los valores iniciales y pide el recálculo de
 * disponibilidad solo del alumno que disparó el pull.
 */
@ExtendWith(MockitoExtension.class)
class CohortEnrollmentWriterTest {

    /** Cohorte del escenario. */
    private static final UUID COHORT = UUID.randomUUID();

    /** Alumno que dispara la reconciliación. */
    private static final UUID STUDENT = UUID.randomUUID();

    /** Otro alumno del lote. */
    private static final UUID CLASSMATE = UUID.randomUUID();

    /** Estado de estudiantes por cohorte, simulado. */
    @Mock
    private StudentCourseRepository studentCourses;

    /** Pedidos de recálculo, simulados. */
    @Mock
    private MandatoryAvailabilityEvents mandatoryAvailability;

    /** Writer bajo prueba. */
    @InjectMocks
    private CohortEnrollmentWriter writer;

    @Nested
    @DisplayName("activateFromEvent")
    class ActivateFromEvent {

        /** Momento del evento. */
        private final Instant occurredAt = Instant.parse("2026-10-01T10:00:00Z");

        @Test
        @DisplayName("si el evento es el más nuevo lo aplica sobre la fila existente")
        void appliesOverAnExistingRow() {
            when(studentCourses.activateIfLatestEvent(COHORT, STUDENT, occurredAt)).thenReturn(1);

            assertThat(writer.activateFromEvent(COHORT, STUDENT, occurredAt)).isTrue();

            verify(studentCourses, never()).save(any());
        }

        @Test
        @DisplayName("si ya hay un evento más nuevo no aplica ni crea")
        void ignoresAnOlderEvent() {
            when(studentCourses.activateIfLatestEvent(COHORT, STUDENT, occurredAt)).thenReturn(0);
            when(studentCourses.findByCourseCohortIdAndStudentId(COHORT, STUDENT))
                    .thenReturn(Optional.of(new StudentCourseEntity()));

            assertThat(writer.activateFromEvent(COHORT, STUDENT, occurredAt)).isFalse();

            verify(studentCourses, never()).save(any());
        }

        @Test
        @DisplayName("sin fila la crea guardando el momento del evento")
        void createsTheRowWithTheEventDate() {
            when(studentCourses.activateIfLatestEvent(COHORT, STUDENT, occurredAt)).thenReturn(0);
            when(studentCourses.findByCourseCohortIdAndStudentId(COHORT, STUDENT)).thenReturn(Optional.empty());

            assertThat(writer.activateFromEvent(COHORT, STUDENT, occurredAt)).isTrue();

            ArgumentCaptor<StudentCourseEntity> saved = ArgumentCaptor.forClass(StudentCourseEntity.class);
            verify(studentCourses).save(saved.capture());
            StudentCourseEntity row = saved.getValue();
            assertThat(row.getCourseCohortId()).isEqualTo(COHORT);
            assertThat(row.getStudentId()).isEqualTo(STUDENT);
            assertThat(row.isActive()).isTrue();
            assertThat(row.getTotalXp()).isZero();
            assertThat(row.getLives()).isEqualTo(3);
            assertThat(row.getLostLives()).isZero();
            assertThat(row.getEnrollmentEventAt()).isEqualTo(occurredAt);
        }
    }

    @Nested
    @DisplayName("deactivateFromEvent")
    class DeactivateFromEvent {

        /** Momento del evento. */
        private final Instant occurredAt = Instant.parse("2026-10-01T11:00:00Z");

        @Test
        @DisplayName("si el evento es el más nuevo desactiva la fila existente")
        void appliesOverAnExistingRow() {
            when(studentCourses.deactivateIfLatestEvent(COHORT, STUDENT, occurredAt)).thenReturn(1);

            writer.deactivateFromEvent(COHORT, STUDENT, occurredAt);

            verify(studentCourses, never()).save(any());
        }

        @Test
        @DisplayName("si ya hay un evento más nuevo no crea nada")
        void ignoresAnOlderEvent() {
            when(studentCourses.deactivateIfLatestEvent(COHORT, STUDENT, occurredAt)).thenReturn(0);
            when(studentCourses.findByCourseCohortIdAndStudentId(COHORT, STUDENT))
                    .thenReturn(Optional.of(new StudentCourseEntity()));

            writer.deactivateFromEvent(COHORT, STUDENT, occurredAt);

            verify(studentCourses, never()).save(any());
        }

        @Test
        @DisplayName("sin fila crea una inactiva con la fecha de la baja")
        void keepsTheUnenrollmentDateWithoutARow() {
            when(studentCourses.deactivateIfLatestEvent(COHORT, STUDENT, occurredAt)).thenReturn(0);
            when(studentCourses.findByCourseCohortIdAndStudentId(COHORT, STUDENT)).thenReturn(Optional.empty());

            writer.deactivateFromEvent(COHORT, STUDENT, occurredAt);

            ArgumentCaptor<StudentCourseEntity> saved = ArgumentCaptor.forClass(StudentCourseEntity.class);
            verify(studentCourses).save(saved.capture());
            assertThat(saved.getValue().isActive()).isFalse();
            assertThat(saved.getValue().getEnrollmentEventAt()).isEqualTo(occurredAt);
        }
    }

    @Nested
    @DisplayName("reflectBatch")
    class ReflectBatch {

        /** Momento en que empezó la lectura de Courses. */
        private final Instant readAt = Instant.parse("2026-10-01T10:00:00Z");

        @Test
        @DisplayName("activa todo el lote")
        void activatesEveryStudentOfTheBatch() {
            when(studentCourses.activateIfLatestEvent(any(), any(), any())).thenReturn(1);

            writer.reflectBatch(COHORT, new LinkedHashSet<>(List.of(STUDENT, CLASSMATE)), STUDENT, readAt);

            verify(studentCourses).activateIfLatestEvent(COHORT, STUDENT, readAt);
            verify(studentCourses).activateIfLatestEvent(COHORT, CLASSMATE, readAt);
        }

        @Test
        @DisplayName("pide el recálculo solo del alumno que disparó el pull")
        void requestsAvailabilityOnlyForTheRequester() {
            when(studentCourses.activateIfLatestEvent(any(), any(), any())).thenReturn(1);

            writer.reflectBatch(COHORT, Set.of(STUDENT, CLASSMATE), STUDENT, readAt);

            verify(mandatoryAvailability).request(COHORT, STUDENT);
            verify(mandatoryAvailability, never()).request(COHORT, CLASSMATE);
        }

        @Test
        @DisplayName("si Courses no reporta al alumno no pide recálculo")
        void noRequestWhenTheRequesterIsNotInTheBatch() {
            when(studentCourses.activateIfLatestEvent(any(), any(), any())).thenReturn(1);

            writer.reflectBatch(COHORT, Set.of(CLASSMATE), STUDENT, readAt);

            verifyNoInteractions(mandatoryAvailability);
        }

        @Test
        @DisplayName("con un lote vacío no escribe nada")
        void emptyBatchWritesNothing() {
            writer.reflectBatch(COHORT, Set.of(), STUDENT, readAt);

            verifyNoInteractions(studentCourses, mandatoryAvailability);
        }
    }
}

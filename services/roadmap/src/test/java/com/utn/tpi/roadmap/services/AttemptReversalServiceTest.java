package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.lives.LiquidationReversalPayload;
import com.utn.tpi.roadmap.models.StudentCourse;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.MessageSource;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Descuento de XP de un intento revertido: fila compensatoria append-only,
 * una sola vez por intento y sin revocar el progreso.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AttemptReversalServiceTest {

    /** Saldo del alumno antes de cada reversión. */
    private static final long TOTAL_XP = 400;

    /** Matrículas simuladas. */
    @Mock
    private StudentCourseRepository studentCourses;

    /** Ledger simulado. */
    @Mock
    private XpMovementRepository movements;

    /** Recálculo de disponibilidad simulado. */
    @Mock
    private MandatoryAvailabilityEvents mandatoryAvailability;

    /** Textos simulados. */
    @Mock
    private MessageSource messages;

    private final UUID eventId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private final UUID courseId = UUID.randomUUID();

    private final UUID attemptId = UUID.randomUUID();

    private final UUID nodeId = UUID.randomUUID();

    private final UUID sectionId = UUID.randomUUID();

    private final UUID roadmapId = UUID.randomUUID();

    private final UUID challengeId = UUID.randomUUID();

    /** Matrícula simulada: se comprueba lo que recibe. */
    private StudentCourseEntity enrollment;

    /** Servicio bajo prueba. */
    private AttemptReversalService service;

    /** Arma una matrícula con saldo y un servicio con sus dobles. */
    @BeforeEach
    void setUp() {
        lenient().when(messages.getMessage(anyString(), any(), any(Locale.class))).thenReturn("log");
        enrollment = mock(StudentCourseEntity.class);
        when(enrollment.toModel()).thenReturn(StudentCourse.builder().totalXp(TOTAL_XP).build());
        when(studentCourses.findWithLockByCourseCohortIdAndStudentId(courseId, studentId))
                .thenReturn(Optional.of(enrollment));
        service = new AttemptReversalService(studentCourses, movements, mandatoryAvailability, messages);
    }

    private XpMovementEntity.XpMovementEntityBuilder row(int revision, String status, long xp) {
        return XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(courseId).studentId(studentId)
                .challengeId(challengeId).sectionId(sectionId).roadmapId(roadmapId).nodeId(nodeId)
                .attemptId(attemptId).attemptNumber(2).resultRevision(revision).status(status).xp(xp).score(90)
                .maxScore(100);
    }

    private void givenAttempt(XpMovementEntity... rows) {
        when(movements.findByAttemptIdOrderByResultRevisionAsc(attemptId)).thenReturn(List.of(rows));
    }

    private void reverse() {
        service.reverse(eventId, new LiquidationReversalPayload(studentId, courseId, attemptId));
    }

    private XpMovementEntity storedRow() {
        ArgumentCaptor<XpMovementEntity> stored = ArgumentCaptor.forClass(XpMovementEntity.class);
        verify(movements).saveAndFlush(stored.capture());
        return stored.getValue();
    }

    private long totalAfterReversal() {
        ArgumentCaptor<StudentCourse> state = ArgumentCaptor.forClass(StudentCourse.class);
        verify(enrollment).updateFrom(state.capture());
        return state.getValue().getTotalXp();
    }

    /** Fila compensatoria del intento. */
    @Nested
    class CompensatingRow {

        /** Un intento aprobado se compensa con su XP en negativo, sin nota. */
        @Test
        void compensatesAnApprovedClosure() {
            givenAttempt(row(1, "APPROVED", 100).build());

            reverse();

            XpMovementEntity stored = storedRow();
            assertAll(
                    () -> assertEquals(eventId, stored.getEventId()),
                    () -> assertEquals(-100, stored.getXp()),
                    () -> assertEquals(0L, stored.getTargetExperience()),
                    () -> assertEquals(2, stored.getResultRevision()),
                    () -> assertEquals(1, stored.getPreviousResultRevision()),
                    () -> assertEquals(XpMovementEntity.STATUS_REVERSED, stored.getStatus()),
                    () -> assertTrue(stored.isReversal()),
                    () -> assertNull(stored.getScore()),
                    () -> assertNull(stored.getMaxScore()));
        }

        /** La fila conserva a qué alumno, intento y nodo pertenece. */
        @Test
        void keepsTheIdentityOfTheClosure() {
            givenAttempt(row(1, "APPROVED", 100).build());

            reverse();

            XpMovementEntity stored = storedRow();
            assertAll(
                    () -> assertEquals(courseId, stored.getCourseCohortId()),
                    () -> assertEquals(studentId, stored.getStudentId()),
                    () -> assertEquals(challengeId, stored.getChallengeId()),
                    () -> assertEquals(attemptId, stored.getAttemptId()),
                    () -> assertEquals(nodeId, stored.getNodeId()),
                    () -> assertEquals(sectionId, stored.getSectionId()),
                    () -> assertEquals(roadmapId, stored.getRoadmapId()),
                    () -> assertEquals(2, stored.getAttemptNumber()));
        }

        /** Con rectificaciones se descuenta el neto y se usa la revisión siguiente. */
        @Test
        void compensatesTheNetOfARectifiedAttempt() {
            givenAttempt(row(1, "APPROVED", 100).build(), row(2, "APPROVED", 100).build());

            reverse();

            XpMovementEntity stored = storedRow();
            assertAll(
                    () -> assertEquals(-200, stored.getXp()),
                    () -> assertEquals(3, stored.getResultRevision()),
                    () -> assertEquals(2, stored.getPreviousResultRevision()));
        }

        /** Sin XP igual queda la fila: es lo que frena una rectificación posterior. */
        @Test
        void storesTheRowEvenWithoutXp() {
            givenAttempt(row(1, "DISAPPROVE", 0).build());

            reverse();

            assertEquals(0, storedRow().getXp());
            assertEquals(TOTAL_XP, totalAfterReversal());
        }

        /** Una repetición de nodo aprobado sigue fuera del ranking por notas. */
        @Test
        void keepsThePostPassRepeatMark() {
            givenAttempt(row(1, "APPROVED", 0).postPassRepeat(true).build());

            reverse();

            assertTrue(storedRow().isPostPassRepeat());
        }
    }

    /** Efecto sobre el saldo del alumno. */
    @Nested
    class Balance {

        /** La XP que sumó al curso se resta de {@code total_xp}. */
        @Test
        void subtractsFromTheCourseTotal() {
            givenAttempt(row(1, "APPROVED", 100).build());

            reverse();

            assertEquals(300, totalAfterReversal());
        }

        /** La XP propia de un roadmap sale del ledger: {@code total_xp} no cambia. */
        @Test
        void leavesTheCourseTotalWhenTheXpWasNotCounted() {
            givenAttempt(row(1, "APPROVED", 100).countedInCourse(false).build());

            reverse();

            assertFalse(storedRow().isCountedInCourse());
            verify(enrollment, never()).updateFrom(any());
        }

        /** La XP puede habilitar desafíos obligatorios: se recalcula la disponibilidad. */
        @Test
        void requestsTheAvailabilityRecalculation() {
            givenAttempt(row(1, "APPROVED", 100).build());

            reverse();

            verify(mandatoryAvailability).request(courseId, studentId);
        }
    }

    /** Puede llegar más de una respuesta por intento. */
    @Nested
    class Idempotency {

        /** Una segunda respuesta no descuenta de nuevo. */
        @Test
        void ignoresAnAttemptAlreadyReversed() {
            givenAttempt(row(1, "APPROVED", 100).build(),
                    row(2, XpMovementEntity.STATUS_REVERSED, -100).build());

            reverse();

            verify(movements, never()).saveAndFlush(any());
            verify(enrollment, never()).updateFrom(any());
            verify(mandatoryAvailability, never()).request(any(), any());
        }
    }

    /** Lo que no se puede conciliar va a la DLT. */
    @Nested
    class Rejections {

        /** Un alumno sin matrícula no tiene saldo que ajustar. */
        @Test
        void rejectsAStudentWithoutEnrollment() {
            when(studentCourses.findWithLockByCourseCohortIdAndStudentId(courseId, studentId))
                    .thenReturn(Optional.empty());

            assertThrows(NonRetryableEventException.class, AttemptReversalServiceTest.this::reverse);
            verify(movements, never()).saveAndFlush(any());
        }

        /** Un intento que Roadmap no registró no tiene XP que compensar. */
        @Test
        void rejectsAnAttemptWithoutRows() {
            givenAttempt();

            assertThrows(NonRetryableEventException.class, AttemptReversalServiceTest.this::reverse);
        }

        /** Sin la revisión 1 no hay cierre del que copiar la identidad. */
        @Test
        void rejectsAnAttemptWithoutItsClosure() {
            givenAttempt(row(2, "APPROVED", 100).build());

            assertThrows(NonRetryableEventException.class, AttemptReversalServiceTest.this::reverse);
        }

        /** Un intento de otro alumno no se descuenta de este saldo. */
        @Test
        void rejectsAnAttemptOfAnotherStudent() {
            givenAttempt(row(1, "APPROVED", 100).studentId(UUID.randomUUID()).build());

            assertThrows(NonRetryableEventException.class, AttemptReversalServiceTest.this::reverse);
            verify(movements, never()).saveAndFlush(any());
        }

        /** Un intento de otra cohorte no se descuenta de este saldo. */
        @Test
        void rejectsAnAttemptOfAnotherCourse() {
            givenAttempt(row(1, "APPROVED", 100).courseCohortId(UUID.randomUUID()).build());

            assertThrows(NonRetryableEventException.class, AttemptReversalServiceTest.this::reverse);
            verify(movements, never()).saveAndFlush(any());
        }
    }
}

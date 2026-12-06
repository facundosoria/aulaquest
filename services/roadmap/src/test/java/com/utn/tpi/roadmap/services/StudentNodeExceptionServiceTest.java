package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentNodeExceptionDtos.Request;
import com.utn.tpi.roadmap.dtos.StudentNodeExceptionDtos.Response;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Excepciones por alumno: validaciones del contrato, alta/reemplazo con restauración y baja idempotente.
 */
class StudentNodeExceptionServiceTest {

    /** Reloj fijo: el futuro de {@code available_until} se mide contra este instante. */
    private static final Instant NOW = Instant.parse("2026-11-13T12:00:00Z");

    private final UUID cohort = UUID.randomUUID();

    private final UUID node = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private StudentNodeExceptionRepository exceptions;

    private EnrollmentResolver enrollment;

    private final MandatoryAvailabilityEvents availabilityEvents = mock(MandatoryAvailabilityEvents.class);

    private StudentNodeExceptionService service;

    @BeforeEach
    void setUp() {
        exceptions = mock(StudentNodeExceptionRepository.class);
        enrollment = mock(EnrollmentResolver.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new StudentNodeExceptionService(exceptions, enrollment, clock, availabilityEvents);
        when(enrollment.isLocallyEnrolled(cohort, student)).thenReturn(true);
        when(exceptions.saveAndFlush(any(StudentNodeExceptionEntity.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("ambos valores nulos: 400 y no se toca la base")
    void upsert_should_rejectEmpty_when_bothValuesAreNull() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.upsert(cohort, node, student, new Request(null, null, "motivo"), professor));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals("student-exception.empty", error.getMessageKey());
        verifyNoInteractions(exceptions);
    }

    @Test
    @DisplayName("fin de ventana que no es futuro: 400")
    void upsert_should_rejectUntilNotInTheFuture() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.upsert(cohort, node, student,
                        new Request(NOW.minus(Duration.ofMinutes(1)), null, null), professor));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals("student-exception.until-not-future", error.getMessageKey());
        verify(exceptions, never()).saveAndFlush(any());
        verifyNoInteractions(availabilityEvents);
    }

    @Test
    @DisplayName("fin igual a ahora tampoco es futuro: 400")
    void upsert_should_rejectUntilEqualToNow() {
        assertThrows(ApiException.class,
                () -> service.upsert(cohort, node, student, new Request(NOW, null, null), professor));
    }

    @Test
    @DisplayName("alumno fuera de la cohorte: 422 y no se guarda")
    void upsert_should_rejectStudentOutsideTheCohort() {
        UUID stranger = UUID.randomUUID();
        when(enrollment.isLocallyEnrolled(cohort, stranger)).thenReturn(false);

        ApiException error = assertThrows(ApiException.class,
                () -> service.upsert(cohort, node, stranger, new Request(NOW.plusSeconds(3600), null, null),
                        professor));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, error.getStatusCode());
        assertEquals("student-exception.student-not-enrolled", error.getMessageKey());
        verify(exceptions, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("alta: restaura una fila dada de baja antes de buscar la vigente, y audita al profesor")
    void upsert_should_restoreThenCreate_and_auditTheProfessor() {
        Instant until = NOW.plus(Duration.ofDays(1));
        when(exceptions.findByNodeIdAndStudentId(node, student)).thenReturn(Optional.empty());

        Response response = service.upsert(cohort, node, student, new Request(until, 2, "  reabre  "), professor);

        verify(exceptions).restoreDeleted(node, student);
        assertEquals(student, response.studentId());
        assertEquals(until, response.availableUntil());
        assertEquals(2, response.allowedRetries());
        assertEquals("reabre", response.note());
        assertEquals(professor, response.createdBy());
        assertEquals(professor, response.updatedBy());
        assertEquals(NOW, response.updatedAt());
    }

    @Test
    @DisplayName("reemplazo: actualiza la fila viva y conserva al creador")
    void upsert_should_replaceLiveRow_keepingTheCreator() {
        UUID creator = UUID.randomUUID();
        StudentNodeExceptionEntity live = StudentNodeExceptionEntity.create(cohort, node, student, creator,
                NOW.minus(Duration.ofDays(1)));
        when(exceptions.findByNodeIdAndStudentId(node, student)).thenReturn(Optional.of(live));

        Response response = service.upsert(cohort, node, student, new Request(null, 4, null), professor);

        assertNull(response.availableUntil());
        assertEquals(4, response.allowedRetries());
        assertNull(response.note());
        assertEquals(creator, response.createdBy());
        assertEquals(professor, response.updatedBy());
        verify(availabilityEvents).request(cohort, student);
    }

    @Test
    @DisplayName("choque de escritura concurrente: 409 con el código de reintento")
    void upsert_should_mapConcurrentSaveTo409() {
        when(exceptions.findByNodeIdAndStudentId(node, student)).thenReturn(Optional.empty());
        when(exceptions.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("unique"));

        ApiException error = assertThrows(ApiException.class,
                () -> service.upsert(cohort, node, student, new Request(NOW.plusSeconds(60), null, null), professor));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("student-exception.concurrent-save", error.getMessageKey());
        verifyNoInteractions(availabilityEvents);
    }

    @Test
    @DisplayName("baja: marca la fila viva como dada de baja y registra quién la quitó")
    void revoke_should_softDeleteLiveRow() {
        StudentNodeExceptionEntity live = StudentNodeExceptionEntity.create(cohort, node, student, professor,
                NOW.minus(Duration.ofDays(1)));
        when(exceptions.findByNodeIdAndStudentId(node, student)).thenReturn(Optional.of(live));

        service.revoke(node, student, professor);

        assertTrue(live.getDeletedAt() != null);
        assertEquals(NOW, live.getUpdatedAt());
        verify(availabilityEvents).request(cohort, student);
    }

    @Test
    @DisplayName("baja idempotente: sin fila viva no hace nada")
    void revoke_should_beNoOp_when_noLiveRow() {
        when(exceptions.findByNodeIdAndStudentId(node, student)).thenReturn(Optional.empty());

        service.revoke(node, student, professor);

        verify(exceptions, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("listado: solo las vivas, proyectadas al contrato del profesor")
    void listOf_should_projectLiveRows() {
        StudentNodeExceptionEntity live = StudentNodeExceptionEntity.create(cohort, node, student, professor,
                NOW.minus(Duration.ofDays(1)));
        live.update(NOW.plusSeconds(3600), null, "nota", professor, NOW);
        when(exceptions.findByNodeIdOrderByCreatedAtAsc(node)).thenReturn(List.of(live));

        List<Response> rows = service.listOf(node);

        assertEquals(1, rows.size());
        assertEquals(student, rows.get(0).studentId());
        assertEquals("nota", rows.get(0).note());
    }
}

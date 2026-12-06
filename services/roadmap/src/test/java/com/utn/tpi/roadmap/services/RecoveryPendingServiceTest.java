package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.InventoryAccountNotFoundException;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryRequestRejectedException;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Proyección de {@code recovery_pending}: absoluta ({@code currentLives() == 0}),
 * idempotente, omite al alumno sin matrícula, conserva el valor previo si
 * Accounting no responde y escribe con un UPDATE dirigido (sin pisar el resto
 * de la fila). El valor no decide el Gate.
 */
@ExtendWith(MockitoExtension.class)
class RecoveryPendingServiceTest {

    /** Matrículas, simuladas. */
    @Mock
    private StudentCourseRepository studentCourses;

    /** Vidas de Accounting, simuladas. */
    @Mock
    private InventoryClient inventory;

    /** Servicio bajo prueba. */
    private RecoveryPendingService service;

    private final UUID courseId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    /**
     * Arma el servicio con sus dobles.
     */
    @BeforeEach
    void setUp() {
        service = new RecoveryPendingService(studentCourses, inventory);
    }

    /**
     * Con cero vidas totales, la proyección queda en {@code true} con un UPDATE dirigido.
     */
    @Test
    void setsTrueWhenThereAreZeroCurrentLives() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 0, 0));

        service.applyLifeMovement(courseId, studentId);

        verify(studentCourses).updateRecoveryPending(courseId, studentId, true);
        verify(studentCourses, never()).save(any());
    }

    /**
     * Con todas las vidas reservadas, la proyección queda en {@code false} aunque el valor
     * previo fuera {@code true} (absoluta, no incremental).
     */
    @Test
    void setsFalseWhenAllCurrentLivesAreReserved() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 2, 2));

        service.applyLifeMovement(courseId, studentId);

        verify(studentCourses).updateRecoveryPending(courseId, studentId, false);
    }

    /**
     * Repetir el mismo movimiento da el mismo resultado (idempotente y
     * agnóstico al orden): el cálculo relee el estado, no lo acumula.
     */
    @Test
    void isIdempotentWhenRepeated() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 0, 0));

        service.applyLifeMovement(courseId, studentId);
        service.applyLifeMovement(courseId, studentId);

        verify(studentCourses, times(2)).updateRecoveryPending(courseId, studentId, true);
    }

    /**
     * Accounting caído conserva el valor previo: no escribe ni lanza.
     */
    @Test
    void keepsPreviousWhenAccountingIsUnavailable() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId))
                .thenThrow(new InventoryUnavailableException(new RuntimeException("timeout")));

        service.applyLifeMovement(courseId, studentId);

        verify(studentCourses, never()).updateRecoveryPending(eq(courseId), eq(studentId), anyBoolean());
    }

    /**
     * Una cuenta ausente en Accounting (faltante de datos, no caída) conserva
     * el valor previo.
     */
    @Test
    void keepsPreviousWhenAccountIsMissing() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId))
                .thenThrow(new InventoryAccountNotFoundException(courseId, studentId, new RuntimeException("404")));

        service.applyLifeMovement(courseId, studentId);

        verify(studentCourses, never()).updateRecoveryPending(eq(courseId), eq(studentId), anyBoolean());
    }

    /**
     * Una consulta que Accounting rechaza con 4xx (por ejemplo, el token
     * técnico sin scope) conserva el valor previo: no escribe ni lanza.
     */
    @Test
    void keepsPreviousWhenAccountingRejectsTheRequest() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId)).thenThrow(new InventoryRequestRejectedException(
                HttpStatus.FORBIDDEN, new RuntimeException("403")));

        service.applyLifeMovement(courseId, studentId);

        verify(studentCourses, never()).updateRecoveryPending(eq(courseId), eq(studentId), anyBoolean());
    }

    /**
     * Sin fila de matrícula no hay dónde proyectar: no consulta vidas ni escribe.
     */
    @Test
    void skipsWhenThereIsNoStudentCourseRow() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(false);

        service.applyLifeMovement(courseId, studentId);

        verifyNoInteractions(inventory);
        verify(studentCourses, never()).updateRecoveryPending(eq(courseId), eq(studentId), anyBoolean());
    }

    /**
     * Descarta la entrada cacheada antes de releer: así no proyecta el valor
     * previo al movimiento cuando la caché está caliente.
     */
    @Test
    void invalidatesTheCachedLivesBeforeReading() {
        when(studentCourses.existsByCourseCohortIdAndStudentId(courseId, studentId)).thenReturn(true);
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 0, 0));

        service.applyLifeMovement(courseId, studentId);

        InOrder order = inOrder(inventory);
        order.verify(inventory).invalidateLives(courseId, studentId);
        order.verify(inventory).fetchLives(courseId, studentId);
    }
}

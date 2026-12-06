package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.parameters.DynamicParameterCache;
import com.utn.tpi.roadmap.parameters.ParameterCatalog;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Ejecuta el recálculo de disponibilidad en una transacción propia por
 * estudiante (#252). El recálculo no debe arrastrar ni hacer rollback de la
 * transacción que lo disparó; {@link MandatoryAvailabilityService#checkAndEmit}
 * abre esa transacción al escribir.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MandatoryAvailabilityRecalculator {

    /** Dynamic settings, read once per complete recalculation. */
    private final DynamicParameterCache parameters;

    /** Cálculo y persistencia de la disponibilidad. */
    private final MandatoryAvailabilityService availabilityService;

    /** Matrículas activas para el backfill y el recálculo periódico. */
    private final StudentCourseRepository studentCourses;

    /**
     * Recalcula a todos los estudiantes con matrícula activa, en lotes keyset,
     * para no cargar la tabla completa en memoria. Cada lote pide las filas con
     * identificador posterior al último procesado: si una matrícula se da de
     * baja entre lotes, las siguientes no se desplazan y ningún alumno queda
     * salteado. Un alumno que falla (por ejemplo, Courses no responde) no corta
     * el lote.
     * <p>P2 pendiente: no hay lock de líder distribuido; dos instancias pueden
     * recorrer la misma tabla. La escritura idempotente por alumno evita
     * corromper contadores, pero duplica trabajo y llamadas externas.
     */
    public void recalculateAllActive() {
        int batchSize = parameters.integer(ParameterCatalog.BATCH_SIZE, ParameterCatalog.DEFAULT_BATCH_SIZE);
        log.info("Iniciando recálculo de disponibilidad en lotes de {} matrículas activas", batchSize);
        UUID lastId = null;
        while (true) {
            List<StudentCourseEntity> batch = nextBatch(lastId, batchSize);
            if (batch.isEmpty()) {
                break;
            }
            log.info("Recalculando disponibilidad: {} matrículas posteriores a {}", batch.size(),
                    lastId == null ? "el inicio" : lastId);
            for (StudentCourseEntity enrollment : batch) {
                recalculateSafely(enrollment);
            }
            lastId = batch.getLast().getId();
        }
    }

    /**
     * Recalcula un estudiante. La escritura bloquea la fila antes de calcular y
     * reintenta una vez si dos disparadores crean la fila a la vez, así el
     * unique de {@code student_mandatory_availability} no pierde el evento.
     *
     * @param courseCohortId cohorte escolar
     * @param studentId estudiante
     */
    public void recalculateStudent(UUID courseCohortId, UUID studentId) {
        availabilityService.checkAndEmit(courseCohortId, studentId);
    }

    private List<StudentCourseEntity> nextBatch(UUID lastId, int batchSize) {
        PageRequest limit = PageRequest.of(0, batchSize);
        return lastId == null
                ? studentCourses.findActiveBatch(limit)
                : studentCourses.findActiveBatchAfter(lastId, limit);
    }

    private void recalculateSafely(StudentCourseEntity enrollment) {
        try {
            recalculateStudent(enrollment.getCourseCohortId(), enrollment.getStudentId());
        } catch (RuntimeException ex) {
            log.error("Error al recalcular disponibilidad para estudiante {} en cohorte {}: {}",
                    enrollment.getStudentId(), enrollment.getCourseCohortId(), ex.getMessage(), ex);
        }
    }
}

package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

/**
 * Escribe en {@code student_course} las matrículas ya leídas de Courses. Es una
 * clase aparte de {@link CourseCohortSyncService} porque {@code @Transactional}
 * no se aplica entre métodos de la misma clase, y la lectura remota tiene que
 * quedar afuera de la transacción: esperar a Courses con una abierta retiene
 * una conexión de la base hasta que termina el recorrido de páginas.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
class CohortEnrollmentWriter {

    /** Cantidad inicial de vidas otorgadas al matricular un estudiante. */
    private static final int INITIAL_LIVES = 3;

    /** Estado de estudiantes por cohorte. */
    private final StudentCourseRepository studentCourses;

    /** Disponibilidad de desafíos para Tema 11 (#252). */
    private final MandatoryAvailabilityEvents mandatoryAvailability;

    /**
     * Refleja el lote en una transacción propia, para que confirme aunque el
     * llamador esté en una lectura. Solo pide el recálculo de disponibilidad
     * del alumno que disparó el pull: el resto queda para el backfill periódico.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentIds alumnos con matrícula validada en Courses
     * @param requestedStudentId alumno que disparó la reconciliación
     * @param readAt momento en que empezó la lectura de Courses
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void reflectBatch(UUID courseCohortId, Set<UUID> studentIds, UUID requestedStudentId, Instant readAt) {
        for (UUID studentId : studentIds) {
            activateFromEvent(courseCohortId, studentId, readAt);
        }
        if (studentIds.contains(requestedStudentId)) {
            mandatoryAvailability.request(courseCohortId, requestedStudentId);
        }
    }

    /**
     * Activa la matrícula por un evento o una lectura de Courses, salvo que ya se
     * haya aplicado un hecho más nuevo. Una fila existente que no cambió es ese
     * caso; si no existe la crea con los valores iniciales. Nunca lee y regraba la
     * entidad completa: un {@code save} con una foto vieja pisaría el
     * {@code total_xp} o las vidas que {@link ProgressService} acaba de escribir
     * con bloqueo pesimista.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param occurredAt momento del hecho en Courses
     * @return true si el hecho se aplicó
     */
    boolean activateFromEvent(UUID courseCohortId, UUID studentId, Instant occurredAt) {
        Instant eventAt = columnPrecision(occurredAt);
        if (studentCourses.activateIfLatestEvent(courseCohortId, studentId, eventAt) > 0) {
            return true;
        }
        if (studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId).isPresent()) {
            return false;
        }
        create(courseCohortId, studentId, true, eventAt);
        return true;
    }

    /**
     * Desactiva la matrícula por un evento de Courses, salvo que ya se haya
     * aplicado uno más nuevo. Sin fila crea una inactiva que guarda la fecha: el
     * outbox de Courses reprograma un envío fallido y sigue con el siguiente, así
     * que la baja puede llegar antes que su alta, aun con la misma clave.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param occurredAt momento del hecho en Courses
     */
    void deactivateFromEvent(UUID courseCohortId, UUID studentId, Instant occurredAt) {
        Instant eventAt = columnPrecision(occurredAt);
        if (studentCourses.deactivateIfLatestEvent(courseCohortId, studentId, eventAt) == 0
                && studentCourses.findByCourseCohortIdAndStudentId(courseCohortId, studentId).isEmpty()) {
            create(courseCohortId, studentId, false, eventAt);
        }
    }

    /**
     * Lleva el momento a la precisión de la columna. Sin esto la base redondea lo
     * que guarda pero compara el parámetro entero, y un evento con el mismo
     * instante podría verse más viejo que el ya aplicado.
     * @param occurredAt momento del hecho en Courses
     * @return el mismo momento, en microsegundos
     */
    private static Instant columnPrecision(Instant occurredAt) {
        return occurredAt.truncatedTo(ChronoUnit.MICROS);
    }

    private void create(UUID courseCohortId, UUID studentId, boolean active, Instant occurredAt) {
        StudentCourseEntity created = new StudentCourseEntity();
        created.setCourseCohortId(courseCohortId);
        created.setStudentId(studentId);
        created.setActive(active);
        created.setTotalXp(0L);
        created.setLives(INITIAL_LIVES);
        created.setLostLives(0);
        created.setEnrollmentEventAt(occurredAt);
        studentCourses.save(created);
    }
}

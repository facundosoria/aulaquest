package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Estado de estudiantes por cohorte.
 */
public interface StudentCourseRepository extends JpaRepository<StudentCourseEntity, UUID> {

    /** Nombre del parámetro de cohorte en las consultas. */
    String COURSE_COHORT_ID = "courseCohortId";

    /** Nombre del parámetro de estudiante en las consultas. */
    String STUDENT_ID = "studentId";

    /**
     * Estado de un estudiante en una cohorte. Incluye bajas: quien filtra por
     * matrícula vigente mira {@code active}.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @return el estado, si hay fila
     */
    Optional<StudentCourseEntity> findByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);

    /**
     * Estudiantes con matrícula activa en una cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los identificadores de los estudiantes
     */
    @Query("SELECT s.studentId FROM StudentCourseEntity s WHERE s.courseCohortId = :courseCohortId AND s.active = true")
    List<UUID> findStudentIdsByCourseCohortId(@Param(COURSE_COHORT_ID) UUID courseCohortId);

    /**
     * Matrículas activas de una cohorte, paginadas en orden estable por
     * estudiante (arranque en frío para consumidores de servicio, #134).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param pageable página pedida
     * @return página de matrículas activas
     */
    @Query("SELECT s FROM StudentCourseEntity s WHERE s.courseCohortId = :courseCohortId AND s.active = true "
            + "ORDER BY s.studentId")
    Page<StudentCourseEntity> pageActiveByCourseCohortId(@Param(COURSE_COHORT_ID) UUID courseCohortId,
                                                         Pageable pageable);

    /**
     * Matrículas activas de una cohorte, en orden estable por estudiante:
     * el ranking (HU-24) las reordena y necesita una entrada determinista.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return las matrículas activas
     */
    List<StudentCourseEntity> findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(UUID courseCohortId);

    /**
     * Alumnos con matrícula activa en la cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return cantidad de alumnos activos
     */
    long countByCourseCohortIdAndActiveTrue(UUID courseCohortId);

    /**
     * Primer lote de matrículas activas del sistema, en orden estable por
     * identificador (keyset para el recálculo periódico de disponibilidad, #252).
     * @param pageable tamaño del lote (se usa la página 0)
     * @return matrículas activas ordenadas por identificador
     */
    @Query("SELECT s FROM StudentCourseEntity s WHERE s.active = true ORDER BY s.id ASC")
    List<StudentCourseEntity> findActiveBatch(Pageable pageable);

    /**
     * Lote de matrículas activas con identificador posterior al último
     * procesado (keyset, #252). No usa offset: una baja entre lotes no desplaza
     * filas ni saltea alumnos.
     * @param lastId último identificador procesado
     * @param pageable tamaño del lote (se usa la página 0)
     * @return matrículas activas ordenadas por identificador
     */
    @Query("SELECT s FROM StudentCourseEntity s WHERE s.active = true AND s.id > :lastId ORDER BY s.id ASC")
    List<StudentCourseEntity> findActiveBatchAfter(@Param("lastId") UUID lastId, Pageable pageable);

    /**
     * Estado de un estudiante con bloqueo de escritura (H3): serializa
     * resultados concurrentes del mismo estudiante para que uno no pise el
     * {@code total_xp} que calculó el otro; no afecta a otros estudiantes.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @return el estado, si hay fila (activa o de baja)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StudentCourseEntity s WHERE s.courseCohortId = :courseCohortId AND s.studentId = :studentId")
    Optional<StudentCourseEntity> findWithLockByCourseCohortIdAndStudentId(
            @Param(COURSE_COHORT_ID) UUID courseCohortId, @Param(STUDENT_ID) UUID studentId);

    /**
     * Indica si hay fila para el par curso/alumno, activa o de baja.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @return true si existe la fila
     */
    boolean existsByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);

    /**
     * Actualiza SOLO {@code recovery_pending} (UPDATE dirigido: no pisa el resto).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param recoveryPending valor a escribir
     * @return filas afectadas (0 si no hay matrícula vigente)
     */
    @Modifying
    @Transactional
    @Query("UPDATE StudentCourseEntity s SET s.recoveryPending = :recoveryPending "
            + "WHERE s.courseCohortId = :courseCohortId AND s.studentId = :studentId AND s.deletedAt IS NULL")
    int updateRecoveryPending(@Param(COURSE_COHORT_ID) UUID courseCohortId, @Param(STUDENT_ID) UUID studentId,
                              @Param("recoveryPending") boolean recoveryPending);

    /**
     * Sube la máxima SOLO si la supera (UPDATE dirigido: no pisa el resto).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param maxStreak nueva máxima
     * @return filas afectadas (0 si no la supera o no hay matrícula)
     */
    @Modifying
    @Transactional
    @Query("UPDATE StudentCourseEntity s SET s.maxStreak = :maxStreak "
            + "WHERE s.courseCohortId = :courseCohortId AND s.studentId = :studentId "
            + "AND s.deletedAt IS NULL AND s.maxStreak < :maxStreak")
    int updateMaxStreak(@Param(COURSE_COHORT_ID) UUID courseCohortId, @Param(STUDENT_ID) UUID studentId,
                        @Param("maxStreak") int maxStreak);

    /**
     * Aplica el alta de un evento solo si no hay uno más nuevo, sin tocar XP ni
     * vidas (UPDATE dirigido). El mismo evento repetido no cambia el resultado.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param occurredAt momento del hecho en Courses
     * @return filas afectadas (0 si no existe o hay un evento más nuevo)
     */
    @Modifying
    @Transactional
    @Query("UPDATE StudentCourseEntity s SET s.active = true, s.enrollmentEventAt = :occurredAt "
            + "WHERE s.courseCohortId = :courseCohortId AND s.studentId = :studentId AND s.deletedAt IS NULL "
            + "AND (s.enrollmentEventAt IS NULL OR s.enrollmentEventAt <= :occurredAt)")
    int activateIfLatestEvent(@Param(COURSE_COHORT_ID) UUID courseCohortId, @Param(STUDENT_ID) UUID studentId,
                              @Param("occurredAt") Instant occurredAt);

    /**
     * Aplica la baja de un evento solo si no hay uno más nuevo.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param occurredAt momento del hecho en Courses
     * @return filas afectadas (0 si no existe o hay un evento más nuevo)
     */
    @Modifying
    @Transactional
    @Query("UPDATE StudentCourseEntity s SET s.active = false, s.enrollmentEventAt = :occurredAt "
            + "WHERE s.courseCohortId = :courseCohortId AND s.studentId = :studentId AND s.deletedAt IS NULL "
            + "AND (s.enrollmentEventAt IS NULL OR s.enrollmentEventAt <= :occurredAt)")
    int deactivateIfLatestEvent(@Param(COURSE_COHORT_ID) UUID courseCohortId, @Param(STUDENT_ID) UUID studentId,
                                @Param("occurredAt") Instant occurredAt);
}

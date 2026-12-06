package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.DailyActivityEntity;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Días con actividad por estudiante y cohorte (HU-73, T-73.1).
 */
public interface DailyActivityRepository extends JpaRepository<DailyActivityEntity, UUID> {

    /** Nombre de parámetro JPQL reutilizado. */
    String COURSE_COHORT = "courseCohortId";

    /**
     * Indica si el estudiante ya tiene actividad activa ese día en la cohorte.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param activityDay día calendario
     * @return true si el día ya está registrado y activo
     */
    boolean existsByStudentIdAndCourseCohortIdAndActivityDay(UUID studentId, UUID courseCohortId,
                                                              LocalDate activityDay);

    /**
     * Días activos del estudiante en la cohorte, ordenados cronológicamente.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los días registrados y activos, del más antiguo al más reciente
     */
    List<DailyActivityEntity> findByStudentIdAndCourseCohortIdOrderByActivityDayAsc(UUID studentId,
                                                                                    UUID courseCohortId);

    /**
     * Días con actividad activa del estudiante en la cohorte.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los días registrados y activos
     */
    List<DailyActivityEntity> findByStudentIdAndCourseCohortId(UUID studentId, UUID courseCohortId);

    /** Actividad de toda una cohorte desde una fecha, para agregados de dashboard.
     * @param courseCohortId cohorte consultada
     * @param since fecha inicial inclusiva
     * @return pares de estudiante y día activo
     */
    @Query("SELECT d.studentId, d.activityDay FROM DailyActivityEntity d "
            + "WHERE d.courseCohortId = :courseCohortId AND d.activityDay >= :since")
    List<Object[]> findCohortActivitySince(@Param(COURSE_COHORT) UUID courseCohortId,
                                           @Param("since") LocalDate since);

    /** Actividad de toda una cohorte dentro de un rango inclusivo.
     * @param courseCohortId cohorte consultada
     * @param from inicio inclusivo
     * @param to fin inclusivo
     * @return pares de estudiante y día activo
     */
    @Query("SELECT d.studentId, d.activityDay FROM DailyActivityEntity d "
            + "WHERE d.courseCohortId = :courseCohortId AND d.activityDay >= :from AND d.activityDay <= :to")
    List<Object[]> findCohortActivityBetween(@Param(COURSE_COHORT) UUID courseCohortId,
                                             @Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * Returns the day's row, including deleted entries.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param activityDay día calendario
     * @param organizationId organization owning the activity
     * @return la fila, activa o borrada, si existe
     */
    @Query(value = "SELECT * FROM daily_activity WHERE organization_id = :organizationId AND student_id = :studentId "
            + "AND course_cohort_id = :courseCohortId AND activity_day = :activityDay "
            + "ORDER BY (deleted_at IS NULL) DESC LIMIT 1", nativeQuery = true)
    Optional<DailyActivityEntity> findIncludingDeletedForOrganization(@Param("organizationId") UUID organizationId,
                                                       @Param("studentId") UUID studentId,
                                                       @Param("courseCohortId") UUID courseCohortId,
                                                       @Param("activityDay") LocalDate activityDay);

    /**
     * Finds the activity day in the active organization, including deleted rows.
     * @param studentId student identifier
     * @param courseCohortId cohort identifier
     * @param activityDay activity date
     * @return matching activity row
     */
    default Optional<DailyActivityEntity> findIncludingDeleted(UUID studentId, UUID courseCohortId,
                                                                LocalDate activityDay) {
        return findIncludingDeletedForOrganization(OrganizationContext.requireCurrent(), studentId,
                courseCohortId, activityDay);
    }

    /**
     * Reactivates a deleted row with native SQL.
     * @param organizationId organization owning the row
     * @param id identificador de la fila
     * @return filas afectadas
     */
    @Modifying
    @Transactional
    @Query(value = "UPDATE daily_activity SET deleted_at = NULL WHERE organization_id = :organizationId "
            + "AND id = :id", nativeQuery = true)
    int reactivateForOrganization(@Param("organizationId") UUID organizationId, @Param("id") UUID id);

    /**
     * Reactivates an activity row visible in the current organization.
     * @param id row identifier
     * @return affected rows
     */
    default int reactivateById(UUID id) {
        return reactivateForOrganization(OrganizationContext.requireCurrent(), id);
    }

    /**
     * Counts the day's rows, including deleted entries.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param activityDay día calendario
     * @param organizationId organization owning the activities
     * @return cantidad de filas del día, incluidas las borradas
     */
    @SuppressWarnings("PMD.CommentSize")
    @Query(value = "SELECT COUNT(*) FROM daily_activity WHERE organization_id = :organizationId "
            + "AND student_id = :studentId "
            + "AND course_cohort_id = :courseCohortId AND activity_day = :activityDay", nativeQuery = true)
    long countIncludingDeletedForOrganization(@Param("organizationId") UUID organizationId,
                               @Param("studentId") UUID studentId,
                               @Param("courseCohortId") UUID courseCohortId,
                               @Param("activityDay") LocalDate activityDay);

    /**
     * Counts activity rows for the active organization, including deleted rows.
     * @param studentId student identifier
     * @param courseCohortId cohort identifier
     * @param activityDay activity date
     * @return number of matching rows
     */
    default long countIncludingDeleted(UUID studentId, UUID courseCohortId, LocalDate activityDay) {
        return countIncludingDeletedForOrganization(OrganizationContext.requireCurrent(), studentId,
                courseCohortId, activityDay);
    }
}

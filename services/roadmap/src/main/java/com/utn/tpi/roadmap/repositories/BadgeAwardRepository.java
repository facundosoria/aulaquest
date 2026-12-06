package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Insignias otorgadas.
 */
public interface BadgeAwardRepository extends JpaRepository<BadgeAwardEntity, UUID> {

    /**
     * Insignias que ganó un estudiante en una cohorte (T-22.1).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @return los otorgamientos vigentes
     */
    List<BadgeAwardEntity> findByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);

    /**
     * Si alguien ya ganó la insignia.
     * @param badgeId insignia
     * @return true si tiene al menos un otorgamiento
     */
    boolean existsByBadgeId(UUID badgeId);

    /**
     * Insignias otorgadas, aun dadas de baja: el unique las cuenta (T-21.1).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param organizationId organization owning the rows
     * @return ids de las insignias otorgadas, como texto
     */
    @Query(value = "SELECT CAST(badge_id AS VARCHAR) FROM badge_award WHERE course_cohort_id = :courseCohortId "
            + "AND student_id = :studentId AND organization_id = :organizationId", nativeQuery = true)
    List<String> findBadgeIdsIncludingDeleted(@Param("courseCohortId") UUID courseCohortId,
                                              @Param("studentId") UUID studentId,
                                              @Param("organizationId") UUID organizationId);
    /**
     * Insignias vigentes de cada estudiante de la cohorte, para el desempate
     * del ranking (T-25.1).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return filas {@code [studentId, cantidad]}; sin fila = ninguna
     */
    @Query("SELECT a.studentId, COUNT(a) FROM BadgeAwardEntity a "
            + "WHERE a.courseCohortId = :courseCohortId GROUP BY a.studentId")
    List<Object[]> countAwardsByStudent(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Cuántos alumnos activos ganaron cada insignia en una cohorte.
     * Los dados de baja no cuentan, como en el total con el que se comparan.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return pares insignia y cantidad; sin fila para las que nadie ganó
     */
    @Query("SELECT a.badgeId, COUNT(a) FROM BadgeAwardEntity a "
            + "WHERE a.courseCohortId = :courseCohortId "
            + "AND a.studentId IN (SELECT s.studentId FROM StudentCourseEntity s "
            + "WHERE s.courseCohortId = :courseCohortId AND s.active = true) "
            + "GROUP BY a.badgeId")
    List<Object[]> countAwardsByBadge(@Param("courseCohortId") UUID courseCohortId);
}

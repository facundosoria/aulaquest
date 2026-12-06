package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.CourseBadgeExclusionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Insignias del sistema apagadas por cohorte.
 */
public interface CourseBadgeExclusionRepository extends JpaRepository<CourseBadgeExclusionEntity, UUID> {

    /**
     * Ids de las insignias apagadas en una cohorte.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return los ids, vacío si no hay ninguna
     */
    @Query("SELECT e.badgeId FROM CourseBadgeExclusionEntity e WHERE e.courseCohortId = :courseCohortId")
    List<UUID> findBadgeIdsByCourseCohortId(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Indica si la insignia ya está apagada en la cohorte.
     * @param courseCohortId cohorte
     * @param badgeId insignia
     * @return {@code true} si está apagada
     */
    boolean existsByCourseCohortIdAndBadgeId(UUID courseCohortId, UUID badgeId);

    /**
     * Vuelve a activar la insignia en la cohorte.
     * @param courseCohortId cohorte
     * @param badgeId insignia
     */
    @Modifying
    @Query("DELETE FROM CourseBadgeExclusionEntity e "
            + "WHERE e.courseCohortId = :courseCohortId AND e.badgeId = :badgeId")
    void deleteByCourseCohortIdAndBadgeId(@Param("courseCohortId") UUID courseCohortId,
                                          @Param("badgeId") UUID badgeId);
}

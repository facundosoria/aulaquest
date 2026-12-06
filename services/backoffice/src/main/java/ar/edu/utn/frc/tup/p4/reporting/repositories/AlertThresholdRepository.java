package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for {@link AlertThreshold} entities (HU14).
 */
@Repository
public interface AlertThresholdRepository extends JpaRepository<AlertThreshold, UUID> {

    /**
     * Finds all active non-deleted thresholds configured in the system.
     *
     * @return list of enabled non-deleted thresholds
     */
    List<AlertThreshold> findByEnabledTrueAndDeletedAtIsNull();

    /**
     * Finds all non-deleted thresholds.
     *
     * @return list of non-deleted thresholds
     */
    List<AlertThreshold> findByDeletedAtIsNull();

    /**
     * Finds thresholds for a specific course or global ones.
     *
     * @param courseId course identifier
     * @return list of thresholds
     */
    List<AlertThreshold> findByCourseId(String courseId);

    /**
     * Finds non-deleted thresholds for a specific course or global ones.
     *
     * @param courseId course identifier
     * @return list of thresholds
     */
    @Query("""
            select t from AlertThreshold t
            where (:courseId is null and t.courseId is null or t.courseId = :courseId)
              and t.deletedAt is null
            """)
    List<AlertThreshold> findByCourseIdAndDeletedAtIsNull(@Param("courseId") String courseId);

    /**
     * Finds non-deleted thresholds matching indicator and course.
     *
     * @param indicator indicator type
     * @param courseId course identifier
     * @return optional threshold
     */
    @Query("""
            select t from AlertThreshold t
            where t.indicator = :indicator
              and (:courseId is null and t.courseId is null or t.courseId = :courseId)
              and t.deletedAt is null
            """)
    Optional<AlertThreshold> findByIndicatorAndCourseIdAndDeletedAtIsNull(
            @Param("indicator") AlertIndicator indicator,
            @Param("courseId") String courseId);

    /**
     * Finds non-deleted threshold by ID.
     *
     * @param id threshold identifier
     * @return optional threshold
     */
    Optional<AlertThreshold> findByIdAndDeletedAtIsNull(UUID id);
}

package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for {@link Alert} entities (HU14).
 */
@Repository
public interface AlertRepository extends JpaRepository<Alert, UUID>, JpaSpecificationExecutor<Alert> {

    /** Threshold association fetched with alert windows to avoid N+1 queries. */
    String THRESHOLD_ATTRIBUTE = "threshold";

    /**
     * Finds alerts filtered by lifecycle status.
     *
     * @param status status filter (ACTIVE, RESOLVED)
     * @return list of alerts
     */
    List<Alert> findByStatus(AlertStatus status);

    /**
     * Finds active alert for a threshold and course.
     *
     * @param thresholdId threshold identifier
     * @param courseId course identifier
     * @param status alert status
     * @return optional active alert
     */
    @Query("select a from Alert a where a.threshold.id = :thresholdId "
            + "and ((:courseId is null and a.courseId is null) or a.courseId = :courseId) "
            + "and a.status = :status")
    Optional<Alert> findByThresholdIdAndCourseIdAndStatus(
            @Param("thresholdId") UUID thresholdId,
            @Param("courseId") String courseId,
            @Param("status") AlertStatus status);

    /**
     * Finds an alert window and fetches its thresholds to avoid N+1 queries.
     *
     * @param spec filter specification
     * @param pageable pagination parameters
     * @return page of alerts
     */
    @Override
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    Page<Alert> findAll(Specification<Alert> spec, Pageable pageable);

    /**
     * Finds all alerts ordered by triggered timestamp descending.
     *
     * @return list of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    List<Alert> findAllByOrderByTriggeredAtDesc();

    /**
     * Finds alerts by status ordered by triggered timestamp descending.
     *
     * @param status alert status
     * @return list of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    List<Alert> findByStatusOrderByTriggeredAtDesc(AlertStatus status);

    /**
     * Finds alerts by course ordered by triggered timestamp descending.
     *
     * @param courseId course identifier
     * @return list of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    List<Alert> findByCourseIdOrderByTriggeredAtDesc(String courseId);

    /**
     * Finds alerts by status and course ordered descending by triggeredAt.
     *
     * @param status alert status
     * @param courseId course identifier
     * @return list of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    List<Alert> findByStatusAndCourseIdOrderByTriggeredAtDesc(
            AlertStatus status, String courseId);

    /**
     * Finds page of all alerts.
     *
     * @param pageable pagination parameters
     * @return page of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    Page<Alert> findAllByOrderByTriggeredAtDesc(Pageable pageable);

    /**
     * Finds page of alerts filtered by status.
     *
     * @param status alert status
     * @param pageable pagination parameters
     * @return page of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    Page<Alert> findByStatusOrderByTriggeredAtDesc(AlertStatus status, Pageable pageable);

    /**
     * Finds page of alerts filtered by course.
     *
     * @param courseId course identifier
     * @param pageable pagination parameters
     * @return page of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    Page<Alert> findByCourseIdOrderByTriggeredAtDesc(String courseId, Pageable pageable);

    /**
     * Finds page of alerts filtered by status and course.
     *
     * @param status alert status
     * @param courseId course identifier
     * @param pageable pagination parameters
     * @return page of alerts
     */
    @EntityGraph(attributePaths = THRESHOLD_ATTRIBUTE)
    Page<Alert> findByStatusAndCourseIdOrderByTriggeredAtDesc(
            AlertStatus status, String courseId, Pageable pageable);

    /**
     * Finds alerts for a threshold matching a status.
     *
     * @param thresholdId threshold identifier
     * @param status alert status
     * @return list of matching alerts
     */
    List<Alert> findByThresholdIdAndStatus(UUID thresholdId, AlertStatus status);

    /**
     * Alerts of one status per indicator, for the platform overview (B3).
     *
     * @param status alert status
     * @return one row per indicator with alerts, empty when none
     */
    @Query("""
            select a.indicator as indicator, count(a) as alerts
            from Alert a
            where a.status = :status
            group by a.indicator
            """)
    List<AlertIndicatorCount> countByIndicatorWithStatus(@Param("status") AlertStatus status);

    /**
     * Atomically marks an active, not yet notified alert as notified (S3-28).
     *
     * @param id alert identifier
     * @param now dispatch timestamp
     * @param actor notifying user
     * @return updated row count
     */
    @Modifying
    @Query("UPDATE Alert a SET a.notifiedAt = :now, a.notifiedBy = :actor "
            + "WHERE a.id = :id AND a.status = 'ACTIVE' AND a.notifiedAt IS NULL AND a.deletedAt IS NULL")
    int markNotified(@Param("id") UUID id, @Param("now") OffsetDateTime now, @Param("actor") String actor);

    /**
     * Removes an alert from operational queries, keeping its stored record.
     * @param id alert identifier
     * @param organizationId organization that owns the alert
     * @param now removal timestamp
     * @return 1 if removed, 0 if missing, removed or of another organization
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Alert a SET a.deletedAt = :now "
            + "WHERE a.id = :id AND a.organizationId = :organizationId AND a.deletedAt IS NULL")
    int markDeleted(@Param("id") UUID id, @Param("organizationId") UUID organizationId,
                    @Param("now") OffsetDateTime now);
}

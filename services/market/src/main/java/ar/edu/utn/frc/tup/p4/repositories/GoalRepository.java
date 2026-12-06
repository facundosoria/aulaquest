package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for managing collective goals ({@link GoalEntity},
 * US-9464 T04, Taiga task #9487).
 */
@Repository
public interface GoalRepository extends JpaRepository<GoalEntity, Long>, JpaSpecificationExecutor<GoalEntity> {

    /**
     * Finds a collective goal by its canonical {@code goal_ref} UUID (D19,
     * CA3), used to correlate asynchronous Accounting replies and events back
     * to the owning goal.
     *
     * @param goalRef canonical goal reference UUID
     * @return the goal carrying that reference, if any
     */
    Optional<GoalEntity> findByGoalRef(UUID goalRef);

    /**
     * Finds a non-deleted goal scoped to its owning course cohort. A
     * nonexistent id, a goal belonging to another course, and a logically
     * discarded draft all resolve to an empty {@link Optional}.
     *
     * @param organizationId organization the goal must belong to
     * @param id goal identifier
     * @param courseId course cohort identifier the goal must belong to
     * @return the goal if found in that organization and course, not deleted
     */
    Optional<GoalEntity> findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(
            UUID organizationId, Long id, String courseId);

    /**
     * Acquires a pessimistic write lock on a goal by its identifier (for the
     * contribution calculation of section 3.3).
     *
     * @param id goal identifier
     * @return the locked goal if found
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM GoalEntity g WHERE g.id = :id")
    Optional<GoalEntity> findByIdForUpdate(@Param("id") Long id);

    /**
     * Acquires a pessimistic write lock on a non-deleted goal scoped to its
     * owning organization and course cohort, serializing concurrent
     * contribution clipping, professor edits, and settlement transitions on
     * the same goal row.
     *
     * @param organizationId organization the goal must belong to
     * @param id goal identifier
     * @param courseId course cohort identifier the goal must belong to
     * @return the locked goal if found in that organization and course, not deleted
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT g FROM GoalEntity g
            WHERE g.id = :id
              AND g.organizationId = :organizationId
              AND g.courseId = :courseId
              AND g.deleted = false
            """)
    Optional<GoalEntity> findByIdAndCourseIdAndDeletedFalseForUpdate(
            @Param("organizationId") UUID organizationId,
            @Param("id") Long id,
            @Param("courseId") String courseId);

    /**
     * Finds goals with the given status whose closing time is on or before
     * the specified threshold, bounded by the given limit, used by the scheduled
     * close job.
     *
     * @param status required lifecycle status
     * @param closesAt closing time boundary (inclusive)
     * @param limit maximum number of rows to return
     * @return matching goals eligible for closing
     */
    List<GoalEntity> findByStatusAndClosesAtLessThanEqual(
            GoalStatus status, LocalDateTime closesAt, Limit limit);

    /**
     * Finds all goals with the given status whose closing time is on or before
     * the specified threshold, used by the scheduled close job.
     *
     * @param status required lifecycle status
     * @param closesAt closing time boundary (inclusive)
     * @return matching goals eligible for closing
     */
    default List<GoalEntity> findByStatusAndClosesAtLessThanEqual(
            GoalStatus status, LocalDateTime closesAt) {
        return findByStatusAndClosesAtLessThanEqual(status, closesAt, Limit.unlimited());
    }

    /**
     * Finds the primary key IDs of open, non-deleted goals whose closing
     * deadline falls strictly after {@code now} and on or before
     * {@code windowThreshold}, and that have not yet had their closing-soon
     * notification intent recorded (US-9479 T03 / Task-9561).
     *
     * @param now lower bound for closing deadline (exclusive)
     * @param windowThreshold upper bound for closing deadline (inclusive)
     * @return candidate goal IDs ordered ascending
     */
    @Query("""
            SELECT g.id FROM GoalEntity g
            WHERE g.status = ar.edu.utn.frc.tup.p4.models.enums.GoalStatus.OPEN
              AND g.deleted = false
              AND g.closingSoonNotifiedAt IS NULL
              AND g.closesAt > :now
              AND g.closesAt <= :windowThreshold
            ORDER BY g.id ASC
            """)
    List<Long> findCandidateClosingSoonGoalIds(
            @Param("now") LocalDateTime now,
            @Param("windowThreshold") LocalDateTime windowThreshold);

    /**
     * Finds all goals whose lifecycle status is in the given collection,
     * used during startup recovery of in-flight settlement or forfeiture states.
     *
     * @param statuses lifecycle statuses to recover
     * @return goals matching any of the requested statuses
     */
    List<GoalEntity> findByStatusIn(Collection<GoalStatus> statuses);

    /**
     * Finds a page of non-deleted collective goals of an organization
     * belonging to a course cohort.
     *
     * @param organizationId organization the goals must belong to
     * @param courseId course cohort identifier
     * @param pageable pagination and sorting parameters
     * @return a page of non-deleted goals in the given course
     */
    Page<GoalEntity> findByOrganizationIdAndCourseIdAndDeletedFalse(
            UUID organizationId, String courseId, Pageable pageable);

    /**
     * Finds a page of non-deleted collective goals of an organization
     * belonging to a course cohort filtered by lifecycle status.
     *
     * @param organizationId organization the goals must belong to
     * @param courseId course cohort identifier
     * @param status required goal lifecycle status
     * @param pageable pagination and sorting parameters
     * @return a page of matching non-deleted goals in the given course
     */
    Page<GoalEntity> findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(
            UUID organizationId, String courseId, GoalStatus status, Pageable pageable);

    /**
     * Finds a page of non-deleted collective goals belonging to a course
     * filtered by a collection of lifecycle statuses, used for catalog
     * listings, within an organization.
     *
     * @param organizationId organization the goals must belong to
     * @param courseId course cohort identifier
     * @param statuses allowed goal lifecycle statuses
     * @param pageable pagination and sorting parameters
     * @return a page of matching non-deleted goals in the given course
     */
    Page<GoalEntity> findByOrganizationIdAndCourseIdAndStatusInAndDeletedFalse(
            UUID organizationId, String courseId, Collection<GoalStatus> statuses, Pageable pageable);

    /**
     * Finds all non-deleted collective goals of a course cohort inside one
     * organization, for the cohort archive.
     *
     * @param organizationId organization the goals must belong to
     * @param courseId course cohort identifier
     * @return list of non-deleted goals of the organization in the given course
     */
    List<GoalEntity> findByOrganizationIdAndCourseIdAndDeletedFalse(UUID organizationId, String courseId);

    /**
     * Lists the organizations that own non-deleted goals of a course cohort, so
     * a cohort archive can check its organization against the rows it will
     * touch.
     *
     * @param courseId course cohort identifier
     * @return the distinct organizations, empty when the course has no goal
     */
    @Query("SELECT DISTINCT g.organizationId FROM GoalEntity g WHERE g.courseId = :courseId AND g.deleted = false")
    List<UUID> findOrganizationIdsByCourseId(@Param("courseId") String courseId);
}

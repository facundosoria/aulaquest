package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for Course Activity entities.
 */
@Repository
public interface CourseActivityRepository extends JpaRepository<CourseActivity, UUID> {

    /**
     * Finds an active activity by its identifier.
     *
     * @param id Course Activity identifier
     * @return active activity if present
     */
    Optional<CourseActivity> findByIdAndActiveTrue(UUID id);

    /**
     * Counts the active activities that define completion of a section.
     * @param courseSectionId section identifier
     * @return number of active activities
     */
    long countByCourseSectionIdAndActiveTrue(UUID courseSectionId);

    /**
     * Retrieves every active activity of a section ordered by position.
     *
     * @param courseSectionId Course Section identifier
     * @return active activities ordered by their position
     */
    List<CourseActivity> findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(UUID courseSectionId);

    /**
     * Retrieves every activity (active or given de baja) of several sections in
     * a single query, ordered by position.
     *
     * @param courseSectionIds Course Section identifiers
     * @return the activities of those sections ordered by their position
     */
    List<CourseActivity> findByCourseSectionIdInOrderByOrderIndexAsc(Collection<UUID> courseSectionIds);

    /**
     * Returns the highest position used by the active activities of a section,
     * or {@code -1} when the section has no active activities yet.
     *
     * @param courseSectionId Course Section identifier
     * @return highest order index among active activities, or -1 when none
     */
    @Query("""
        SELECT COALESCE(MAX(a.orderIndex), -1)
        FROM CourseActivity a
        WHERE a.courseSection.id = :courseSectionId AND a.active = true
        """)
    int findMaxOrderIndex(@Param("courseSectionId") UUID courseSectionId);

    /**
     * Loads an active activity taking an exclusive row lock. Used before
     * changing the questions so that no submission can be registered against
     * the old questions while they are being replaced.
     *
     * @param id Course Activity identifier
     * @return locked active activity if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM CourseActivity a WHERE a.id = :id AND a.active = true")
    Optional<CourseActivity> findActiveByIdForUpdate(@Param("id") UUID id);

    /**
     * Loads an active activity taking a shared row lock. Used while grading a
     * submission: concurrent submissions do not block each other, but a
     * concurrent change of the questions waits until the grading commits.
     *
     * @param id Course Activity identifier
     * @return locked active activity if present
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT a FROM CourseActivity a WHERE a.id = :id AND a.active = true")
    Optional<CourseActivity> findActiveByIdForShare(@Param("id") UUID id);
    /**
     * Lists the active quizzes of a cohort that live in an active section.
     *
     * @param courseCohortId Course Cohort identifier
     * @return active quizzes of the cohort
     */
    @Query("""
        SELECT a FROM CourseActivity a
        WHERE a.courseSection.courseCohort.id = :courseCohortId
          AND a.courseSection.active = true
          AND a.active = true
          AND a.activityType = ar.edu.utn.frc.tup.p4.entities.ActivityType.QUIZ
        """)
    List<CourseActivity> findActiveQuizzesByCohort(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Counts the active activities of a cohort in active sections.
     *
     * @param courseCohortId Course Cohort identifier
     * @return number of active activities
     */
    @Query("""
        SELECT COUNT(a) FROM CourseActivity a
        WHERE a.courseSection.courseCohort.id = :courseCohortId
          AND a.courseSection.active = true
          AND a.active = true
        """)
    long countActiveActivitiesByCohort(@Param("courseCohortId") UUID courseCohortId);
}

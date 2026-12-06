package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.StudentActivityCompletion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for student activity progress records.
 */
@Repository
public interface StudentActivityCompletionRepository extends JpaRepository<StudentActivityCompletion, UUID> {

    /**
     * Finds the active progress record of an enrollment over an activity.
     *
     * @param courseActivityId activity identifier
     * @param enrollmentId enrollment identifier
     * @return the active progress record if present
     */
    Optional<StudentActivityCompletion> findByCourseActivityIdAndEnrollmentIdAndActiveTrue(
            UUID courseActivityId, UUID enrollmentId);

    /**
     * Counts completed active activities of one section for one enrollment.
     * @param sectionId prerequisite section identifier
     * @param enrollmentId student enrollment identifier
     * @return number of completed active activities
     */
    @Query("""
        SELECT COUNT(c)
        FROM StudentActivityCompletion c
        WHERE c.enrollment.id = :enrollmentId
          AND c.active = true
          AND c.status = ar.edu.utn.frc.tup.p4.entities.CompletionStatus.COMPLETED
          AND c.courseActivity.active = true
          AND c.courseActivity.courseSection.id = :sectionId
        """)
    long countCompletedActivities(@Param("sectionId") UUID sectionId,
                                  @Param("enrollmentId") UUID enrollmentId);

    /**
     * Counts completed active activities of an enrollment.
     *
     * @param enrollmentId student enrollment identifier
     * @return number of completed active activities
     */
    @Query("""
        SELECT COUNT(c)
        FROM StudentActivityCompletion c
        WHERE c.enrollment.id = :enrollmentId
          AND c.active = true
          AND c.status = ar.edu.utn.frc.tup.p4.entities.CompletionStatus.COMPLETED
          AND c.courseActivity.active = true
          AND c.courseActivity.courseSection.active = true
        """)
    long countCompletedActivitiesByEnrollment(@Param("enrollmentId") UUID enrollmentId);
}

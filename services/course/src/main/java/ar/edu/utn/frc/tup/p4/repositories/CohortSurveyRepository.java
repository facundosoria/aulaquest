package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for frozen cohort survey instances.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface CohortSurveyRepository extends JpaRepository<CohortSurvey, UUID> {

    /**
     * Finds an active survey for a given cohort.
     *
     * @param cohortId cohort identifier
     * @return matching active cohort survey, if found
     */
    Optional<CohortSurvey> findByCourseCohortIdAndActiveTrue(UUID cohortId);

    /**
     * Finds an active survey by its identifier.
     *
     * @param id survey identifier
     * @return matching active survey, if found
     */
    Optional<CohortSurvey> findByIdAndActiveTrue(UUID id);

    /**
     * Finds all active cohort surveys that a given student has pending to complete.
     * A survey is pending if the student has an active VALIDATED enrollment in an
     * ARCHIVED cohort that is still active, but has not yet submitted a
     * participation record. Soft-deleted cohorts are excluded so the list never
     * offers a survey whose form would answer 404.
     *
     * @param studentId student identifier
     * @return list of pending cohort surveys
     */
    @Query("SELECT DISTINCT cs FROM CohortSurvey cs "
            + "JOIN cs.courseCohort c "
            + "JOIN Enrollment e ON e.courseCohort = c "
            + "WHERE e.studentId = :studentId "
            + "AND e.active = true "
            + "AND e.status = ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus.VALIDATED "
            + "AND c.status = ar.edu.utn.frc.tup.p4.entities.CohortStatus.ARCHIVED "
            + "AND c.active = true "
            + "AND cs.active = true "
            + "AND cs.closedAt IS NULL "
            + "AND NOT EXISTS ("
            + "   SELECT p FROM CohortSurveyParticipant p "
            + "   WHERE p.cohortSurvey = cs "
            + "   AND p.studentId = :studentId "
            + "   AND p.active = true"
            + ")")
    List<CohortSurvey> findPendingSurveysForStudent(@Param("studentId") UUID studentId);
}

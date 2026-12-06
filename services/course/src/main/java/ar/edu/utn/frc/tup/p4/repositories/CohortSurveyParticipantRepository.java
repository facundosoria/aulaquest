package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortSurveyParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for student survey completion tracking.
 */
@Repository
public interface CohortSurveyParticipantRepository extends JpaRepository<CohortSurveyParticipant, UUID> {

    /**
     * Checks if a student has already completed a cohort survey.
     *
     * @param cohortSurveyId survey identifier
     * @param studentId student identifier
     * @return true if already completed, false otherwise
     */
    boolean existsByCohortSurveyIdAndStudentIdAndActiveTrue(UUID cohortSurveyId, UUID studentId);

    /**
     * Finds active participation record for a student.
     *
     * @param cohortSurveyId survey identifier
     * @param studentId student identifier
     * @return matching record, if found
     */
    Optional<CohortSurveyParticipant> findByCohortSurveyIdAndStudentIdAndActiveTrue(UUID cohortSurveyId, UUID studentId);

    /**
     * Counts how many students completed this cohort survey.
     *
     * @param cohortSurveyId survey identifier
     * @return count of participating students
     */
    long countByCohortSurveyIdAndActiveTrue(UUID cohortSurveyId);
}

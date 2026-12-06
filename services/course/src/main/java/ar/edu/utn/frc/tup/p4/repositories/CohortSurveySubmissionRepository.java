package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortSurveySubmission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Persistence access for anonymous survey submission envelopes.
 */
@Repository
public interface CohortSurveySubmissionRepository extends JpaRepository<CohortSurveySubmission, UUID> {

    /**
     * Counts the total submissions received for a cohort survey.
     *
     * @param cohortSurveyId survey identifier
     * @return count of submission envelopes
     */
    long countByCohortSurveyIdAndActiveTrue(UUID cohortSurveyId);
}

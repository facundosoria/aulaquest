package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummaryId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for the survey NPS summaries.
 */
@Repository
public interface SurveyNpsSummaryRepository extends JpaRepository<SurveyNpsSummary, SurveyNpsSummaryId> {

    /**
     * Finds the NPS summary of one course.
     *
     * @param courseId course identifier
     * @return the NPS summary, or empty if none exists
     */
    Optional<SurveyNpsSummary> findByCourseId(String courseId);

    /**
     * Finds the NPS summary of one course inside one organization.
     *
     * @param organizationId owner organization
     * @param courseId course identifier
     * @return the NPS summary, or empty if none exists
     */
    Optional<SurveyNpsSummary> findByOrganizationIdAndCourseId(UUID organizationId, String courseId);
}

package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for survey template questions.
 */
@Repository
public interface SurveyTemplateQuestionRepository extends JpaRepository<SurveyTemplateQuestion, UUID> {

    /**
     * Finds an active question by identifier.
     *
     * @param id question identifier
     * @return matching active question, if found
     */
    Optional<SurveyTemplateQuestion> findByIdAndActiveTrue(UUID id);

    /**
     * Finds an active question belonging to a specific section.
     *
     * @param id question identifier
     * @param sectionId section identifier
     * @return matching active question, if found
     */
    Optional<SurveyTemplateQuestion> findByIdAndSectionIdAndActiveTrue(UUID id, UUID sectionId);

    /**
     * Lists all active questions for a section ordered by orderIndex.
     *
     * @param sectionId section identifier
     * @return list of active questions
     */
    List<SurveyTemplateQuestion> findAllBySectionIdAndActiveTrueOrderByOrderIndexAsc(UUID sectionId);
}

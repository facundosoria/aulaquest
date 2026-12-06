package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for survey template sections.
 */
@Repository
public interface SurveyTemplateSectionRepository extends JpaRepository<SurveyTemplateSection, UUID> {

    /**
     * Finds an active section by its identifier.
     *
     * @param id section identifier
     * @return matching active section, if found
     */
    Optional<SurveyTemplateSection> findByIdAndActiveTrue(UUID id);

    /**
     * Finds an active section belonging to a specific template.
     *
     * @param id section identifier
     * @param templateId template identifier
     * @return matching active section, if found
     */
    Optional<SurveyTemplateSection> findByIdAndSurveyTemplateIdAndActiveTrue(UUID id, UUID templateId);

    /**
     * Lists all active sections for a template ordered by orderIndex.
     *
     * @param templateId template identifier
     * @return list of active sections
     */
    List<SurveyTemplateSection> findAllBySurveyTemplateIdAndActiveTrueOrderByOrderIndexAsc(UUID templateId);
}

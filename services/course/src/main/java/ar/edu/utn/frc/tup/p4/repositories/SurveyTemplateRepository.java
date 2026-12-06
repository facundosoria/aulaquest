package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for academic evaluation survey templates.
 */
@Repository
public interface SurveyTemplateRepository extends JpaRepository<SurveyTemplate, UUID> {

    /**
     * Finds an active template by identifier.
     *
     * @param id template identifier
     * @return matching active template, if found
     */
    Optional<SurveyTemplate> findByIdAndActiveTrue(UUID id);

    /**
     * Finds the default active template used system-wide.
     *
     * @return matching default active template, if configured
     */
    Optional<SurveyTemplate> findBySystemDefaultTrueAndActiveTrue();

    /**
     * Lists all active survey templates.
     *
     * @return list of active templates
     */
    List<SurveyTemplate> findAllByActiveTrue();
}

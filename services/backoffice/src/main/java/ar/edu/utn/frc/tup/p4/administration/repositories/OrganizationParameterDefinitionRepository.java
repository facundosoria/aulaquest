package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence queries for organization-owned parameter definitions. */
public interface OrganizationParameterDefinitionRepository
        extends JpaRepository<OrganizationParameterDefinition, UUID>,
        JpaSpecificationExecutor<OrganizationParameterDefinition> {

    /**
     * Finds a definition only inside its owning organization.
     *
     * @param organizationId organization that owns the definition
     * @param paramKey parameter key
     * @return the definition, or empty when this organization does not own it
     */
    Optional<OrganizationParameterDefinition> findByOrganizationIdAndParamKey(UUID organizationId, String paramKey);

    /**
     * Lists definitions for one organization, ordered by key.
     *
     * @param organizationId organization that owns the definitions
     * @return the definitions ordered by parameter key
     */
    List<OrganizationParameterDefinition> findAllByOrganizationIdOrderByParamKeyAsc(UUID organizationId);

    /**
     * Lists definitions of one classification for an organization.
     *
     * @param organizationId organization that owns the definitions
     * @param parameterType COURSE or SYSTEM
     * @return the matching definitions ordered by parameter key
     */
    List<OrganizationParameterDefinition> findAllByOrganizationIdAndParameterTypeOrderByParamKeyAsc(
            UUID organizationId, String parameterType);
}

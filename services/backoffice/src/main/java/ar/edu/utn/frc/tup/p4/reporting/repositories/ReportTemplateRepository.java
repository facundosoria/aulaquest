package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository of the saved report templates (US-15). Every
 * query is bound to one organization and owner: that keeps a template private.
 */
@Repository
public interface ReportTemplateRepository extends JpaRepository<ReportTemplate, Long> {

    /**
     * Lists the templates of one owner, favorites first and then by name.
     *
     * @param organizationId the organization scope
     * @param ownerId the owner
     * @return their templates, empty when there are none
     */
    List<ReportTemplate> findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(
            UUID organizationId, String ownerId);

    /**
     * Finds a template of one owner. The template of someone else is not found.
     *
     * @param id template identifier
     * @param organizationId the organization scope
     * @param ownerId the owner
     * @return the template, empty when it does not exist or belongs to another owner
     */
    Optional<ReportTemplate> findByIdAndOrganizationIdAndOwnerId(Long id, UUID organizationId, String ownerId);
}

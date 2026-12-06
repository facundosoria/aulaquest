package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Repository for organization-specific parameter values. */
@Repository
public interface OrganizationParameterRepository extends JpaRepository<OrganizationParameter, UUID> {

    /**
     * Finds one organization-specific value without crossing tenant boundaries.
     *
     * @param organizationId owning organization identifier
     * @param paramKey global parameter key
     * @return the matching organization override, if present
     */
    Optional<OrganizationParameter> findByOrganizationIdAndParamKey(UUID organizationId, String paramKey);

    /**
     * Locks an existing value so concurrent updates cannot skip a version.
     *
     * @param organizationId owning organization identifier
     * @param paramKey global parameter key
     * @return the matching locked override, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT parameter FROM OrganizationParameter parameter "
            + "WHERE parameter.organizationId = :organizationId AND parameter.paramKey = :paramKey")
    Optional<OrganizationParameter> findForUpdate(
            @Param("organizationId") UUID organizationId, @Param("paramKey") String paramKey);

    /**
     * Lists only the values owned by one organization.
     *
     * @param organizationId owning organization identifier
     * @return all parameter overrides owned by the organization
     */
    List<OrganizationParameter> findAllByOrganizationId(UUID organizationId);
}

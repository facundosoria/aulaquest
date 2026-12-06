package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Repository for organization-specific parameter history. */
@Repository
public interface OrganizationParameterHistoryRepository extends JpaRepository<OrganizationParameterHistory, UUID>,
        JpaSpecificationExecutor<OrganizationParameterHistory> {

    /**
     * Reads one organization's history in ascending version order.
     *
     * @param organizationId owning organization identifier
     * @param paramKey global parameter key
     * @return matching history rows in ascending version order
     */
    List<OrganizationParameterHistory> findAllByOrganizationIdAndParamKeyOrderByVersionAsc(
            UUID organizationId, String paramKey);

    /**
     * Reads one page of an organization's history, newest first.
     *
     * @param organizationId owning organization identifier
     * @param paramKey global parameter key
     * @param pageable page and size to read
     * @return page of history rows in descending version order
     */
    Page<OrganizationParameterHistory> findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
            UUID organizationId, String paramKey, Pageable pageable);

    /**
     * Reads the version right before a given one, in the scope of the same
     * organization and parameter.
     * @param organizationId owning organization identifier
     * @param paramKey global parameter key
     * @param version version the predecessor must be lower than
     * @return the highest-version row below the given version, if any
     */
    Optional<OrganizationParameterHistory> findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(
            UUID organizationId, String paramKey, Integer version);

    /**
     * Reads the most recent history row of one organization's parameter.
     *
     * @param organizationId owning organization identifier
     * @param paramKey global parameter key
     * @return the highest-version row, if any
     */
    Optional<OrganizationParameterHistory> findTopByOrganizationIdAndParamKeyOrderByVersionDesc(
            UUID organizationId, String paramKey);

    /**
     * Reads the latest history row of every parameter an organization ever
     * overrode, so a catalogue read can keep the revision of a removed
     * override.
     *
     * @param organizationId owning organization identifier
     * @return the highest-version row of each parameter key
     */
    @Query("SELECT h FROM OrganizationParameterHistory h WHERE h.organizationId = :organizationId "
            + "AND h.version = (SELECT MAX(x.version) FROM OrganizationParameterHistory x "
            + "WHERE x.organizationId = :organizationId AND x.paramKey = h.paramKey)")
    List<OrganizationParameterHistory> findLatestByOrganizationId(@Param("organizationId") UUID organizationId);
}

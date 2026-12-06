package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;

import java.util.List;
import java.util.UUID;

/**
 * Use case port for the global parameters registry (HU01).
 * Consumed by the REST layer and implemented in {@code services/impl}.
 */
public interface GlobalParameterService {

    /** Key of the parameter that stores the SYS-06 institutional email domains. */
    String INSTITUTIONAL_DOMAINS_PARAMETER = "PAR-26";

    /**
     * Returns one page of the current catalog, without PAR-26 (SYS-06 storage,
     * still readable by key). Organization overrides and owned definitions are
     * resolved, then the type, status and search filters apply and the order is
     * set before slicing, so the totals only count the matching entries.
     * @param query page and size (the size defaults to 100), filters and order
     * @return one page of the matching parameters, never null
     */
    PageDto<ParameterResponseDto> findAll(ParameterCatalogQueryDto query);

    /**
     * Returns the whole current catalog sorted by key, with the same entries
     * as {@link #findAll(ParameterCatalogQueryDto)} without filters: the bare
     * array contract.
     * @return every listed parameter, never null
     */
    List<ParameterResponseDto> findAll();

    /**
     * Returns the current value and version of one parameter.
     *
     * @param key parameter identifier, e.g. "PAR-01"
     * @return the current state of the parameter
     * @throws java.util.NoSuchElementException if the key is not in the registry
     */
    ParameterResponseDto findByKey(String key);

    /**
     * Returns the current value of one parameter for an explicit organization,
     * for a thread that has no request to say which one (an asynchronous job).
     *
     * @param key parameter identifier, e.g. "PAR-18"
     * @param organizationId organization whose value is read; null: the default
     * @return the override of the organization, or the platform default
     */
    ParameterResponseDto findByKeyForOrganization(String key, UUID organizationId);

    /**
     * Resolves the organization override or platform default for the required
     * organization context.
     *
     * @param key parameter identifier, e.g. "PAR-01"
     * @return the effective parameter for the organization
     */
    ParameterResponseDto findEffectiveByKey(String key);

    /**
     * Idempotently initializes PAR-26 from ORGANIZATION_CREATED, including an
     * empty domain list.
     *
     * @param organizationId organization that owns the domain list
     * @param domains allowed email domains; an empty list means unrestricted
     */
    void initializeOrganizationDomains(UUID organizationId, List<String> domains);

    /**
     * Checks a PAR-26 domain list without touching any transaction, so a caller
     * inside its own transaction can reject the list without rolling it back.
     *
     * @param domains allowed email domains; an empty list means unrestricted
     * @throws InvalidParameterValueException if the list breaks the PAR-26 rules
     */
    void validateOrganizationDomains(List<String> domains);

    // Throws ParameterNotFoundException for an unknown key and
    // InvalidParameterValueException when the value breaks its rule. Replaying
    // the same idempotency key returns the previous result, no new version.
    // The change reason is optional: an omitted or blank reason is persisted as an
    // empty string, never as null (the history column is NOT NULL, V7).
    /**
     * Applies a change going forward, creating a new version of the parameter.
     * @param key parameter identifier, e.g. "PAR-01"
     * @param request new value and optional reason for the change
     * @param idempotencyKey client generated key that deduplicates retries
     * @param actorId user who requests the change (X-User-Id)
     * @return the resulting value and version
     */
    ParameterResponseDto update(String key, UpdateParameterRequestDto request, String idempotencyKey,
                                String actorId);

    /**
     * Logically deletes (deprecates) a parameter.
     *
     * @param key parameter identifier, e.g. "PAR-01"
     * @param actorId user who requests the deletion (X-User-Id)
     * @return the deprecated parameter response DTO
     */
    ParameterResponseDto deleteByKey(String key, String actorId);

    /**
     * Returns the historical version log for a given parameter key.
     *
     * @param key parameter identifier, e.g. "PAR-13"
     * @param query page and size; the size defaults to 10
     * @return page of versions, newest first, each with its previous value
     */
    PageDto<ParameterHistoryResponseDto> findHistoryByKey(String key, PageQueryDto query);

    /**
     * Returns the whole version log of a key: the bare array contract.
     *
     * @param key parameter identifier, e.g. "PAR-13"
     * @return every version, newest first, each with its previous value
     */
    List<ParameterHistoryResponseDto> findHistoryByKey(String key);
}

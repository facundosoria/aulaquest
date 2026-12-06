package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.mappers.GlobalParameterMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterChangeRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Organization parameter management over a global catalog: range rules,
 * tenant-specific versions, immutable history and forward-only changes.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class GlobalParameterServiceImpl implements GlobalParameterService {

    /**
     * Parameters edited through the system settings, so the catalog does not list
     * them twice: PAR-26 is the storage of SYS-06. They stay readable, writable and
     * versioned by key; only the catalog listing leaves them out.
     */
    static final Set<String> SYSTEM_SETTING_PARAMETERS =
            Set.of(INSTITUTIONAL_DOMAINS_PARAMETER);

    /**
     * Default page size of the paginated catalog, used when page arrives without size.
     * The catalog can outgrow it, so a consumer of the envelope walks every page.
     */
    private static final int DEFAULT_CATALOG_PAGE_SIZE = 100;

    /** Default page size of the version history. */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /**
     * Role of the actor performing parameter updates/deletions.
     */
    private static final String ACTOR_ROLE_ADMIN = "ADMIN";

    /**
     * Target entity name for audit events.
     */
    private static final String AUDIT_TARGET_ORGANIZATION_PARAMETER = "OrganizationParameter";

    /** Reason recorded in the organization history when its override is removed. */
    private static final String REASON_OVERRIDE_REMOVED = "OVERRIDE_REMOVED";

    /** Reason recorded when an organization-owned definition is deprecated. */
    private static final String REASON_DEFINITION_DELETED = "ORGANIZATION_PARAMETER_DELETED";

    /** Scope of a definition whose value no organization may change. */
    private static final String PLATFORM_SCOPE = "PLATFORM";

    /** Lifecycle status of a usable definition. */
    private static final String STATUS_ACTIVE = "ACTIVE";

    /** Lifecycle status of a deprecated definition. */
    private static final String STATUS_DEPRECATED = "DEPRECATED";

    /** Status of a confirmed parameter value. */
    private static final String STATUS_CONFIRMED = "CONFIRMED";

    /**
     * Global parameter repository.
     */
    private final GlobalParameterRepository globalParameterRepository;

    /** Organization-specific parameter values. */
    private final OrganizationParameterRepository organizationParameterRepository;

    /** Organization-specific parameter history. */
    private final OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    /** Organization-owned parameter metadata. */
    private final OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    /**
     * Dedicated mapper for parameter entities and DTOs.
     */
    private final GlobalParameterMapper parameterMapper;

    /**
     * Idempotency-Key cache for the PUT endpoint (US-01 T12).
     */
    private final IdempotencyKeyGuard idempotencyKeyGuard;

    /**
     * Records the change event in the outbox, in the same transaction (US-01 T4).
     */
    private final ParameterChangeRecorder parameterChangeRecorder;

    /**
     * Publishes administrative actions to the
     * identity.audit.events stream through the
     * transactional outbox (S2 2.3).
     */
    private final AdministrativeAuditPublisher administrativeAuditPublisher;

    /**
     * Checks a new value against the definition of its key (SL-02).
     */
    private final ParameterValidationService parameterValidationService;

    /** Stores or describes parameterDefinitionRepository. */
    private final ParameterDefinitionRepository parameterDefinitionRepository;

    /** Stores or describes parameterCapabilityRepository. */
    private final ParameterCapabilityRepository parameterCapabilityRepository;

    /** Global parameter history repository for platform-level changes. */
    private final GlobalParameterHistoryRepository globalParameterHistoryRepository;

    /** Append-only audit entries sharing the caller transaction. */
    private final AuditRecorder auditRecorder;

    /**
     * Returns one page of the active catalog, without the system-setting
     * parameters ({@link #SYSTEM_SETTING_PARAMETERS}). The filters and the
     * order apply before slicing, so the totals count only the matching entries.
     * @param query page and size (the size defaults to 100), filters and order
     * @return the requested page of the matching parameters
     */
    @Override
    @Transactional(readOnly = true)
    public PageDto<ParameterResponseDto> findAll(ParameterCatalogQueryDto query) {
        return PageDto.of(ParameterCatalogFilter.apply(resolveCatalog(), query), query.resolvedPage(),
                query.resolvedSize(DEFAULT_CATALOG_PAGE_SIZE));
    }

    /**
     * Returns the whole active catalog sorted by key, the same entries the
     * paginated listing slices.
     * @return every listed parameter
     */
    @Override
    @Transactional(readOnly = true)
    public List<ParameterResponseDto> findAll() {
        return resolveCatalog().stream()
                .sorted(Comparator.comparing(ParameterResponseDto::getKey))
                .toList();
    }

    /**
     * Merges the global rows, the organization overrides and the
     * organization-owned definitions of the caller into the whole catalog.
     *
     * @return every listed parameter, in no particular order
     */
    private List<ParameterResponseDto> resolveCatalog() {
        Optional<UUID> organizationId = OrganizationContext.organizationOrGlobalForService();
        List<GlobalParameter> parameters = globalParameterRepository.findAll().stream()
                .filter(parameter -> !SYSTEM_SETTING_PARAMETERS.contains(parameter.getParamKey()))
                .toList();
        Map<String, OrganizationParameter> overrides = new LinkedHashMap<>();
        Map<String, OrganizationParameterHistory> latestRevisions = new LinkedHashMap<>();
        if (organizationId.isPresent()) {
            for (OrganizationParameterHistory latest
                    : organizationParameterHistoryRepository.findLatestByOrganizationId(organizationId.get())) {
                latestRevisions.put(latest.getParamKey(), latest);
            }
            for (OrganizationParameter override
                    : organizationParameterRepository.findAllByOrganizationId(organizationId.get())) {
                overrides.put(override.getParamKey(), override);
            }
        }
        // Every team polls this list: one query for the definitions and one for
        // the capabilities, instead of two per parameter.
        Map<String, ParameterDefinition> definitions = parameterDefinitionRepository.findAll().stream()
                .collect(Collectors.toMap(ParameterDefinition::getParamKey, definition -> definition,
                        (first, second) -> first));
        Map<String, ParameterCapability> capabilities = parameterCapabilityRepository.findAll().stream()
                .collect(Collectors.toMap(capability -> capabilityKey(capability.getOwnerMicroservice(),
                        capability.getParamKey()), capability -> capability, (first, second) -> first));
        Map<String, ParameterResponseDto> resolved = new LinkedHashMap<>();
        parameters.stream().map(parameter -> {
                    ParameterDefinition definition = definitions.get(parameter.getParamKey());
                    ParameterCapability capability = definition == null ? null
                            : capabilities.get(capabilityKey(definition.getOwnerMicroservice(),
                                    definition.getParamKey()));
                    return enrich(toResponse(parameter, overrides.get(parameter.getParamKey()),
                            latestRevisions.get(parameter.getParamKey())), definition, capability);
                }).forEach(response -> resolved.put(response.getKey(), response));
        organizationId.ifPresent(id -> organizationParameterDefinitionRepository
                .findAllByOrganizationIdOrderByParamKeyAsc(id).stream()
                .map(definition -> organizationResponse(id, definition, overrides.get(definition.getParamKey()),
                        latestRevisions.get(definition.getParamKey())))
                .forEach(response -> resolved.put(response.getKey(), response)));
        return List.copyOf(resolved.values());
    }

    /**
     * Returns the active value and version of a parameter by key (e.g. PAR-01).
     *
     * @param key parameter key
     * @return parameter response DTO
     * @throws ParameterNotFoundException if the key does not exist
     */
    @Override
    @Transactional(readOnly = true)
    public ParameterResponseDto findByKey(String key) {
        return resolveByKey(key, OrganizationContext.organizationOrGlobalForService());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ParameterResponseDto findByKeyForOrganization(String key, UUID organizationId) {
        return resolveByKey(key, Optional.ofNullable(organizationId));
    }

    private ParameterResponseDto resolveByKey(String key, Optional<UUID> organizationId) {
        if (organizationId.isPresent()) {
            UUID id = organizationId.get();
            Optional<OrganizationParameterDefinition> organizationDefinition =
                    organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(id, key)
                            .filter(definition -> STATUS_ACTIVE.equals(definition.getStatus()));
            if (organizationDefinition.isPresent()) {
                OrganizationParameter override = organizationParameterRepository
                        .findByOrganizationIdAndParamKey(id, key).orElse(null);
                OrganizationParameterHistory latest = override == null
                        ? organizationParameterHistoryRepository
                                .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(id, key).orElse(null)
                        : null;
                return organizationResponse(id, organizationDefinition.get(), override, latest);
            }
        }
        GlobalParameter parameter = globalParameterRepository.findByParamKey(key)
                .orElseGet(() -> effectiveOrganizationFallback(key, organizationId));
        OrganizationParameter override = organizationId.flatMap(id -> organizationParameterRepository
                .findByOrganizationIdAndParamKey(id, key)).orElse(null);
        OrganizationParameterHistory latest = override != null ? null : organizationId
                .flatMap(id -> organizationParameterHistoryRepository
                        .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(id, key)).orElse(null);
        ParameterResponseDto response = enrich(toResponse(parameter, override, latest));
        organizationId.ifPresent(response::setOrganizationId);
        return response;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ParameterResponseDto findEffectiveByKey(String key) {
        OrganizationContext.requireOrganizationId();
        return findByKey(key);
    }

    /** {@inheritDoc} */
    @Override
    public void validateOrganizationDomains(List<String> domains) {
        EmailDomainRules.validate(INSTITUTIONAL_DOMAINS_PARAMETER, domains);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void initializeOrganizationDomains(UUID organizationId, List<String> domains) {
        if (organizationParameterRepository.findByOrganizationIdAndParamKey(organizationId,
                INSTITUTIONAL_DOMAINS_PARAMETER).isPresent()) {
            return;
        }
        List<String> normalizedDomains = domains == null ? List.of() : List.copyOf(domains);
        parameterValidationService.validateOrThrow(INSTITUTIONAL_DOMAINS_PARAMETER, normalizedDomains);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        // Like update: the override starts above the platform version and any earlier
        // history, so a consumer that discards versions not greater than the one it
        // holds accepts the organization value.
        int platformVersion = globalParameterRepository.findByParamKey(INSTITUTIONAL_DOMAINS_PARAMETER)
                .map(GlobalParameter::getVersion).orElse(0);
        int latestRecorded = organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(organizationId, INSTITUTIONAL_DOMAINS_PARAMETER)
                .map(OrganizationParameterHistory::getVersion).orElse(0);
        int version = Math.max(platformVersion, latestRecorded) + 1;
        OrganizationParameter saved = organizationParameterRepository.saveAndFlush(OrganizationParameter.builder()
                .organizationId(organizationId)
                .paramKey(INSTITUTIONAL_DOMAINS_PARAMETER)
                .value(normalizedDomains)
                .version(version)
                .updatedBy("SYSTEM")
                .updatedAt(now)
                .build());
        organizationParameterHistoryRepository.save(OrganizationParameterHistory.builder()
                .organizationId(organizationId)
                .paramKey(INSTITUTIONAL_DOMAINS_PARAMETER)
                .value(normalizedDomains)
                .version(version)
                .reason("Initial organization email domain rules")
                .updatedBy("SYSTEM")
                .updatedAt(now)
                .build());
        ParameterDefinition definition = parameterDefinitionRepository.findById(INSTITUTIONAL_DOMAINS_PARAMETER)
                .orElseThrow(() -> new ParameterNotFoundException(INSTITUTIONAL_DOMAINS_PARAMETER));
        GlobalParameter event = GlobalParameter.builder().paramKey(INSTITUTIONAL_DOMAINS_PARAMETER)
                .name(definition.getName()).value(saved.getValue()).version(saved.getVersion())
                .status(STATUS_CONFIRMED).valueType(definition.getValueType())
                .parameterType(definition.getParameterType()).updatedBy(saved.getUpdatedBy())
                .updatedAt(saved.getUpdatedAt()).build();
        parameterChangeRecorder.record(event, List.of(), organizationId);
        auditRecorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .eventType(AuditActions.PARAMETER_CHANGED)
                .entityType(AuditEntityTypes.GLOBAL_PARAMETER)
                .entityKey(INSTITUTIONAL_DOMAINS_PARAMETER)
                .entityLabel(definition.getName())
                .actorId(saved.getUpdatedBy())
                .actorKind(AuditActorKind.SYSTEM)
                .oldValue(null)
                .newValue(normalizedDomains)
                .reason("Initial organization email domain rules")
                .build());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ParameterResponseDto update(String key, UpdateParameterRequestDto request, String idempotencyKey,
                                       String actorId) {
        Optional<UUID> organizationIdOpt = OrganizationContext.currentOrganizationId();
        if (organizationIdOpt.isEmpty()) {
            // Platform changes keep Kafka auditing only:
            // audit_entry requires an organization.
            return updatePlatformParameter(key, request, idempotencyKey, actorId);
        }
        UUID organizationId = organizationIdOpt.get();
        if (idempotencyKey != null) {
            Optional<ParameterResponseDto> cached = idempotencyKeyGuard.findCached(idempotencyKey, organizationId);
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        OrganizationParameterDefinition organizationDefinition = organizationParameterDefinitionRepository
                .findByOrganizationIdAndParamKey(organizationId, key)
                .filter(definition -> STATUS_ACTIVE.equals(definition.getStatus())).orElse(null);
        GlobalParameter parameter = globalParameterRepository.findDefinitionForUpdate(key)
                .orElseGet(() -> organizationDefinition == null
                        ? effectiveOrganizationFallback(key, Optional.of(organizationId))
                        : syntheticParameter(organizationDefinition));

        Optional<ParameterDefinition> definitionOpt = parameterDefinitionRepository.findById(key);
        Object newValue = checkedNewValue(key, definitionOpt, organizationDefinition, request.getValue(), true);

        OrganizationParameter override = organizationParameterRepository
                .findForUpdate(organizationId, key).orElse(null);
        Object previousValue = override == null ? parameter.getValue() : override.getValue();
        LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);
        // A removed override keeps its history rows, so the next version must
        // clear them as well.
        int latestRecorded = organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(organizationId, key)
                .map(OrganizationParameterHistory::getVersion).orElse(0);
        int version = Math.max(override == null ? parameter.getVersion() : override.getVersion(),
                latestRecorded) + 1;
        OrganizationParameter savedOverride = override == null
                ? OrganizationParameter.builder()
                        .organizationId(organizationId)
                        .paramKey(key)
                        .value(newValue)
                        .version(version)
                        .updatedBy(actorId)
                        .updatedAt(updatedAt)
                        .build()
                : updateOverride(override, newValue, version, actorId, updatedAt);
        savedOverride = organizationParameterRepository.saveAndFlush(savedOverride);

        syncOrganizationDefinitionMetadata(organizationDefinition, request);

        OrganizationParameterHistory history = OrganizationParameterHistory.builder()
                .organizationId(organizationId)
                .paramKey(savedOverride.getParamKey())
                .value(savedOverride.getValue())
                .version(savedOverride.getVersion())
                .reason(request.getReason() == null ? "" : request.getReason().trim())
                .updatedBy(actorId)
                .updatedAt(savedOverride.getUpdatedAt())
                .build();
        organizationParameterHistoryRepository.save(history);

        // Outbox and cross-team audit in the same transaction
        GlobalParameter eventParameter = eventParameter(parameter, savedOverride);
        parameterChangeRecorder.record(eventParameter, previousValue, organizationId);
        publishAuditEvent(AuditActions.PARAMETER_CHANGED, eventParameter, previousValue, actorId, organizationId);
        auditRecorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .eventType(AuditActions.PARAMETER_CHANGED)
                .entityType(AuditEntityTypes.GLOBAL_PARAMETER)
                .entityKey(key)
                .entityLabel(organizationDefinition == null ? parameter.getName() : organizationDefinition.getName())
                .actorId(actorId).actorRole(ACTOR_ROLE_ADMIN)
                .actorKind(AdministrativeAuditActorKind.resolve(actorId))
                .oldValue(previousValue).newValue(savedOverride.getValue())
                .reason(history.getReason().isEmpty() ? null : history.getReason())
                .build());

        ParameterResponseDto response = organizationDefinition == null
                ? enrich(toResponse(parameter, savedOverride))
                : organizationResponse(organizationId, organizationDefinition, savedOverride, null);
        if (idempotencyKey != null) {
            idempotencyKeyGuard.remember(idempotencyKey, key, response, organizationId);
        }
        return response;
    }

    private ParameterResponseDto updatePlatformParameter(String key, UpdateParameterRequestDto request,
                                                         String idempotencyKey, String actorId) {
        if (idempotencyKey != null) {
            Optional<ParameterResponseDto> cached = idempotencyKeyGuard.findCached(idempotencyKey, null);
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        GlobalParameter parameter = globalParameterRepository.findDefinitionForUpdate(key)
                .orElseThrow(() -> new ParameterNotFoundException(key));

        Optional<ParameterDefinition> definitionOpt = parameterDefinitionRepository.findById(key);
        Object newValue = checkedNewValue(key, definitionOpt, null, request.getValue(), false);

        Object previousValue = parameter.getValue();
        LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);
        int version = parameter.getVersion() + 1;
        parameter.setValue(newValue);
        parameter.setVersion(version);
        parameter.setUpdatedBy(actorId);
        parameter.setUpdatedAt(updatedAt);

        syncPlatformDefinitionMetadata(parameter, definitionOpt, request);
        GlobalParameter saved = globalParameterRepository.saveAndFlush(parameter);

        GlobalParameterHistory history = GlobalParameterHistory.builder()
                .paramKey(saved.getParamKey())
                .value(saved.getValue())
                .version(saved.getVersion())
                .reason(request.getReason() == null ? "" : request.getReason().trim())
                .updatedBy(actorId)
                .updatedAt(saved.getUpdatedAt())
                .build();
        globalParameterHistoryRepository.save(history);

        parameterChangeRecorder.record(saved, previousValue, null);
        publishAuditEvent(AuditActions.PARAMETER_CHANGED, saved, previousValue, actorId, null);

        ParameterResponseDto response = enrich(toResponse(saved, null));
        if (idempotencyKey != null) {
            idempotencyKeyGuard.remember(idempotencyKey, key, response, null);
        }
        return response;
    }

    /**
     * Removes the organization's override; shared rows are never deprecated.
     * @param key parameter key
     * @param actorId actor identifier
     * @return the parameter as the organization sees it after the removal
     * @throws ParameterNotFoundException if the key does not exist
     * @throws BackofficeException 403 for a PLATFORM key, 409 without override
     */
    @Override
    @Transactional
    public ParameterResponseDto deleteByKey(String key, String actorId) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        OrganizationParameterDefinition organizationDefinition = organizationParameterDefinitionRepository
                .findByOrganizationIdAndParamKey(organizationId, key)
                .filter(definition -> STATUS_ACTIVE.equals(definition.getStatus())).orElse(null);
        if (organizationDefinition != null) {
            return deprecateOrganizationDefinition(organizationId, organizationDefinition, actorId);
        }
        GlobalParameter parameter = globalParameterRepository.findByParamKey(key)
                .orElseGet(() -> effectiveOrganizationFallback(key, Optional.of(organizationId)));
        OrganizationParameter override = organizationParameterRepository
                .findForUpdate(organizationId, key).orElse(null);
        LocalDateTime removedAt = LocalDateTime.now(ZoneOffset.UTC);

        if (override != null) {
            Object previousValue = override.getValue();
            int version = override.getVersion() + 1;
            organizationParameterRepository.delete(override);
            organizationParameterRepository.flush();

            OrganizationParameterHistory removal = OrganizationParameterHistory.builder()
                    .organizationId(organizationId)
                    .paramKey(key)
                    .value(parameter.getValue())
                    .version(version)
                    .reason(REASON_OVERRIDE_REMOVED)
                    .updatedBy(actorId)
                    .updatedAt(removedAt)
                    .build();
            organizationParameterHistoryRepository.save(removal);

            GlobalParameter eventParameter = GlobalParameter.builder()
                    .paramKey(key)
                    .value(parameter.getValue())
                    .version(version)
                    .parameterType(parameter.getParameterType())
                    .updatedBy(actorId)
                    .updatedAt(removedAt)
                    .build();
            parameterChangeRecorder.record(eventParameter, previousValue, organizationId);
            publishAuditEvent(AuditActions.PARAMETER_DELETED, eventParameter, previousValue, actorId, organizationId);
            auditRecorder.record(AuditRecord.builder()
                    .organizationId(organizationId)
                    .eventType(AuditActions.PARAMETER_DELETED)
                    .entityType(AuditEntityTypes.GLOBAL_PARAMETER)
                    .entityKey(key).entityLabel(parameter.getName())
                    .actorId(actorId).actorRole(ACTOR_ROLE_ADMIN)
                    .actorKind(AdministrativeAuditActorKind.resolve(actorId))
                    .oldValue(previousValue).newValue(parameter.getValue())
                    .reason(REASON_OVERRIDE_REMOVED)
                    .build());

            return enrich(toResponse(parameter, null, removal));
        }

        // Without an override there is nothing of this organization to remove: the
        // shared row and its definition belong to every organization, so they are never
        // deprecated from a tenant context.
        boolean platformOwned = parameterDefinitionRepository.findById(key).map(ParameterDefinition::getScope)
                .filter(PLATFORM_SCOPE::equals).isPresent();
        if (platformOwned) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.FORBIDDEN,
                    Map.of("key", key), "Platform parameter " + key + " cannot be removed by an organization");
        }
        throw new BackofficeException(HttpStatus.CONFLICT, BackofficeErrorCode.CONFLICT, Map.of("key", key),
                "Parameter " + key + " has no organization override to remove");
    }

    private ParameterResponseDto enrich(ParameterResponseDto response) {
        if (response == null) {
            return null;
        }
        ParameterDefinition definition = parameterDefinitionRepository.findById(response.getKey()).orElse(null);
        ParameterCapability capability = definition == null ? null
                : parameterCapabilityRepository.findByOwnerMicroserviceAndParamKey(
                        definition.getOwnerMicroservice(), definition.getParamKey()).orElse(null);
        return enrich(response, definition, capability);
    }

    private ParameterResponseDto enrich(ParameterResponseDto response, ParameterDefinition definition,
            ParameterCapability capability) {
        if (response == null) {
            return null;
        }
        String key = response.getKey();
        response.setDynamic(!key.startsWith("PAR-") && !key.startsWith("SYS-"));
        if (definition == null) {
            return response;
        }
        if (definition.getParameterType() != null) {
            response.setParameterType(definition.getParameterType());
        }
        response.setOwnerMicroservice(definition.getOwnerMicroservice());
        response.setScope(definition.getScope() == null ? PLATFORM_SCOPE : definition.getScope());
        response.setOrigin(definition.getOrigin());
        response.setDrift(false);
        if (capability != null) {
            response.setReadiness(capability.getReadiness());
            response.setDrift(capability.isDrift());
        }
        return response;
    }

    /**
     * Normalizes (1000.0 to 1000) and validates a value; PLATFORM keys refuse it.
     * @param key parameter key
     * @param definitionOpt platform definition, if any
     * @param organizationDefinition definition the organization owns, or null
     * @param rawValue value as received
     * @param isOrganizationContext whether the change comes from an organization
     * @return the normalized, valid value
     */
    private Object checkedNewValue(String key, Optional<ParameterDefinition> definitionOpt,
                                   OrganizationParameterDefinition organizationDefinition,
                                   Object rawValue, boolean isOrganizationContext) {
        if (organizationDefinition != null) {
            Object value = ParameterValueRules.normalize(key, organizationDefinition.getValueType(), rawValue);
            parameterValidationService.validateOrThrow(validationDefinition(organizationDefinition), value);
            return value;
        }
        if (isOrganizationContext && definitionOpt.map(ParameterDefinition::getScope)
                .filter(PLATFORM_SCOPE::equals).isPresent()) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.FORBIDDEN,
                    Map.of("key", key), "Platform parameter " + key + " cannot be overridden by an organization");
        }
        Object value = ParameterValueRules.normalize(key,
                definitionOpt.map(ParameterDefinition::getValueType).orElse(null), rawValue);
        parameterValidationService.validateOrThrow(key, value);
        return value;
    }

    private ParameterResponseDto organizationResponse(UUID organizationId,
                                                      OrganizationParameterDefinition definition,
                                                      OrganizationParameter override,
                                                      OrganizationParameterHistory latest) {
        Object value = override == null ? definition.getDefaultValue() : override.getValue();
        int version = override == null ? 1 : override.getVersion();
        LocalDateTime updatedAt = override == null ? definition.getCreatedAt() : override.getUpdatedAt();
        if (override == null && latest != null && latest.getVersion() > version) {
            version = latest.getVersion();
            updatedAt = latest.getUpdatedAt();
        }
        String resolvedStatus = STATUS_DEPRECATED.equals(definition.getStatus()) ? STATUS_DEPRECATED : STATUS_CONFIRMED;
        return ParameterResponseDto.builder()
                .key(definition.getParamKey())
                .name(definition.getName())
                .description(definition.getDescription())
                .value(value)
                .version(version)
                .status(resolvedStatus)
                .valueType(definition.getValueType())
                .parameterType(definition.getParameterType())
                .updatedAt(updatedAt)
                .organizationId(organizationId)
                .scope("ORGANIZATION")
                .ownerMicroservice(definition.getOwnerMicroservice())
                .origin(definition.getOrigin())
                .dynamic(true)
                .drift(false)
                .build();
    }

    private GlobalParameter effectiveOrganizationFallback(String key, Optional<UUID> organizationId) {
        if (organizationId.isEmpty() || !INSTITUTIONAL_DOMAINS_PARAMETER.equals(key)) {
            throw new ParameterNotFoundException(key);
        }
        ParameterDefinition definition = parameterDefinitionRepository.findById(key)
                .orElseThrow(() -> new ParameterNotFoundException(key));
        return GlobalParameter.builder().paramKey(key).name(definition.getName())
                .description(definition.getDescription()).value(List.of()).version(0).status(STATUS_CONFIRMED)
                .valueType(definition.getValueType()).parameterType(definition.getParameterType())
                .updatedAt(definition.getCreatedAt()).build();
    }

    private GlobalParameter syntheticParameter(OrganizationParameterDefinition definition) {
        return GlobalParameter.builder().paramKey(definition.getParamKey()).name(definition.getName())
                .description(definition.getDescription()).value(definition.getDefaultValue()).version(1)
                .status(STATUS_CONFIRMED).valueType(definition.getValueType()).parameterType(definition.getParameterType())
                .updatedBy(definition.getCreatedBy()).updatedAt(definition.getCreatedAt()).build();
    }

    private ParameterDefinition validationDefinition(OrganizationParameterDefinition definition) {
        return ParameterDefinition.builder().paramKey(definition.getParamKey()).name(definition.getName())
                .description(definition.getDescription()).ownerMicroservice(definition.getOwnerMicroservice())
                .parameterType(definition.getParameterType()).valueType(definition.getValueType())
                .validationRules(definition.getValidationRules()).defaultValue(definition.getDefaultValue())
                .status(definition.getStatus()).scope("ORGANIZATION").origin(definition.getOrigin())
                .createdAt(definition.getCreatedAt()).createdBy(definition.getCreatedBy()).build();
    }

    private ParameterResponseDto deprecateOrganizationDefinition(UUID organizationId,
                                                                 OrganizationParameterDefinition definition,
                                                                 String actorId) {
        OrganizationParameter override = organizationParameterRepository
                .findForUpdate(organizationId, definition.getParamKey())
                .orElseThrow(() -> new ParameterNotFoundException(definition.getParamKey()));
        LocalDateTime deletedAt = LocalDateTime.now(ZoneOffset.UTC);
        definition.setStatus("DEPRECATED");
        organizationParameterDefinitionRepository.save(definition);
        organizationParameterRepository.delete(override);
        organizationParameterRepository.flush();
        int version = override.getVersion() + 1;
        OrganizationParameterHistory history = organizationParameterHistoryRepository.save(
                OrganizationParameterHistory.builder().organizationId(organizationId)
                        .paramKey(definition.getParamKey()).value(override.getValue()).version(version)
                        .reason(REASON_DEFINITION_DELETED).updatedBy(actorId).updatedAt(deletedAt).build());
        GlobalParameter event = syntheticParameter(definition);
        event.setValue(override.getValue());
        event.setVersion(version);
        event.setUpdatedBy(actorId);
        event.setUpdatedAt(deletedAt);
        parameterChangeRecorder.record(event, override.getValue(), organizationId);
        publishAuditEvent(AuditActions.PARAMETER_DELETED, event, override.getValue(), actorId, organizationId);
        auditRecorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .eventType(AuditActions.PARAMETER_DELETED)
                .entityType(AuditEntityTypes.PARAMETER_DEFINITION)
                .entityKey(definition.getParamKey()).entityLabel(definition.getName())
                .actorId(actorId).actorRole(ACTOR_ROLE_ADMIN)
                .actorKind(AdministrativeAuditActorKind.resolve(actorId))
                .oldValue(override.getValue()).newValue(null)
                .reason(REASON_DEFINITION_DELETED)
                .build());
        ParameterResponseDto response = organizationResponse(organizationId, definition, null, history);
        response.setStatus("DEPRECATED");
        return response;
    }

    private void syncOrganizationDefinitionMetadata(OrganizationParameterDefinition organizationDefinition,
                                                   UpdateParameterRequestDto request) {
        if (organizationDefinition == null) {
            return;
        }
        boolean hasName = request.getName() != null && !request.getName().isBlank();
        if (hasName) {
            organizationDefinition.setName(request.getName().trim());
        }
        if (request.getDescription() != null) {
            organizationDefinition.setDescription(request.getDescription().trim());
        }
        if (hasName || request.getDescription() != null) {
            organizationParameterDefinitionRepository.save(organizationDefinition);
        }
    }

    private void syncPlatformDefinitionMetadata(GlobalParameter parameter, Optional<ParameterDefinition> definitionOpt,
                                                UpdateParameterRequestDto request) {
        boolean hasName = request.getName() != null && !request.getName().isBlank();
        if (hasName) {
            parameter.setName(request.getName().trim());
        }
        if (request.getDescription() != null) {
            parameter.setDescription(request.getDescription().trim());
        }
        if (definitionOpt.isPresent()) {
            ParameterDefinition definition = definitionOpt.get();
            if (hasName) {
                definition.setName(request.getName().trim());
            }
            if (request.getDescription() != null) {
                definition.setDescription(request.getDescription().trim());
            }
            parameterDefinitionRepository.save(definition);
        }
    }

    private static String capabilityKey(String owner, String paramKey) {
        return owner + "|" + paramKey;
    }

    /**
     * Publishes the parameter change or deletion to the transactional audit outbox.
     * @param action audit action
     * @param saved persisted parameter entity
     * @param previousValue value before the change
     * @param actorId actor identifier
     * @param organizationId owning organization
     */
    private void publishAuditEvent(String action, GlobalParameter saved, Object previousValue, String actorId,
                                   UUID organizationId) {
        AdministrativeAuditEventDto auditPayload = AdministrativeAuditEventDto.builder()
                .action(action)
                .target(organizationId == null ? "GlobalParameter" : AUDIT_TARGET_ORGANIZATION_PARAMETER)
                .targetKey(saved.getParamKey())
                .oldValue(previousValue == null ? null : toSnapshot(previousValue))
                .newValue(toSnapshot(saved.getValue()))
                .actorId(actorId)
                .actorRole(ACTOR_ROLE_ADMIN)
                .build();

        administrativeAuditPublisher.publish(auditPayload, organizationId);
    }

    /**
     * Converts a parameter value to a snapshot map
     * for the audit event.
     *
     * @param val parameter value
     * @return snapshot map, never null
     */
    private Map<String, Object> toSnapshot(Object val) {
        if (val == null) {
            return Collections.emptyMap();
        }
        if (val instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return result;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("value", val);
        return snapshot;
    }

    /**
     * Returns the version change history for a given parameter key with diffs.
     *
     * @param key parameter key
     * @param query page and size; the size defaults to {@link #DEFAULT_PAGE_SIZE}
     * @return page of history response DTOs ordered newest to oldest
     * @throws ParameterNotFoundException if the parameter does not exist
     */
    @Override
    @Transactional(readOnly = true)
    public PageDto<ParameterHistoryResponseDto> findHistoryByKey(String key, PageQueryDto query) {
        return historyPage(key, PageRequest.of(query.resolvedPage(), query.resolvedSize(DEFAULT_PAGE_SIZE)));
    }

    /**
     * Returns the whole version log of a key, newest first; the oldest entry
     * gets the same previous value the paginated history gives it.
     *
     * @param key parameter key
     * @return every version of the key
     * @throws ParameterNotFoundException if the parameter does not exist
     */
    @Override
    @Transactional(readOnly = true)
    public List<ParameterHistoryResponseDto> findHistoryByKey(String key) {
        return historyPage(key, Pageable.unpaged()).getContent();
    }

    private PageDto<ParameterHistoryResponseDto> historyPage(String key, Pageable pageable) {
        Optional<UUID> organizationIdOpt = OrganizationContext.currentOrganizationId();
        if (organizationIdOpt.isEmpty()) {
            if (!globalParameterRepository.existsByParamKey(key) && !INSTITUTIONAL_DOMAINS_PARAMETER.equals(key)) {
                throw new ParameterNotFoundException(key);
            }
            return globalHistoryPage(key, pageable);
        }
        UUID organizationId = organizationIdOpt.get();
        Optional<OrganizationParameterDefinition> ownedDefinition = organizationParameterDefinitionRepository
                .findByOrganizationIdAndParamKey(organizationId, key);
        if (!globalParameterRepository.existsByParamKey(key) && ownedDefinition.isEmpty()
                && !INSTITUTIONAL_DOMAINS_PARAMETER.equals(key)) {
            throw new ParameterNotFoundException(key);
        }
        return organizationHistoryPage(organizationId, key, ownedDefinition, pageable);
    }

    private PageDto<ParameterHistoryResponseDto> globalHistoryPage(String key, Pageable pageable) {
        Page<GlobalParameterHistory> page =
                globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(key, pageable);
        List<GlobalParameterHistory> rows = page.getContent();
        List<ParameterHistoryResponseDto> dtos = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Object previousValue;
            if (i + 1 < rows.size()) {
                previousValue = rows.get(i + 1).getValue();
            } else {
                previousValue = globalParameterHistoryRepository
                        .findTopByParamKeyAndVersionLessThanOrderByVersionDesc(key, rows.get(i).getVersion())
                        .map(GlobalParameterHistory::getValue)
                        .orElse(null);
            }
            dtos.add(parameterMapper.toHistoryDto(rows.get(i), previousValue));
        }
        return PageDto.of(dtos, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private PageDto<ParameterHistoryResponseDto> organizationHistoryPage(
            UUID organizationId, String key, Optional<OrganizationParameterDefinition> ownedDefinition,
            Pageable pageable) {
        Page<OrganizationParameterHistory> page = organizationParameterHistoryRepository
                .findAllByOrganizationIdAndParamKeyOrderByVersionDesc(organizationId, key, pageable);
        List<OrganizationParameterHistory> rows = page.getContent();
        List<ParameterHistoryResponseDto> dtos = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Object previousValue;
            if (i + 1 < rows.size()) {
                previousValue = rows.get(i + 1).getValue();
            } else {
                previousValue = organizationParameterHistoryRepository
                        .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(
                                organizationId, key, rows.get(i).getVersion())
                        .map(OrganizationParameterHistory::getValue)
                        .orElseGet(() -> organizationBaseline(key, ownedDefinition));
            }
            dtos.add(parameterMapper.toHistoryDto(rows.get(i), previousValue));
        }
        return PageDto.of(dtos, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private Object organizationBaseline(String key, Optional<OrganizationParameterDefinition> ownedDefinition) {
        return globalParameterRepository.findByParamKey(key).map(GlobalParameter::getValue)
                .orElseGet(() -> ownedDefinition.map(OrganizationParameterDefinition::getDefaultValue)
                        .orElse(List.of()));
    }

    private OrganizationParameter updateOverride(OrganizationParameter override, Object value, int version,
                                                 String actorId, LocalDateTime updatedAt) {
        override.setValue(value);
        override.setVersion(version);
        override.setUpdatedBy(actorId);
        override.setUpdatedAt(updatedAt);
        return override;
    }

    private ParameterResponseDto toResponse(GlobalParameter parameter, OrganizationParameter override) {
        return toResponse(parameter, override, null);
    }

    // With no override, the latest revision the organization recorded (the
    // removal of its override) keeps the version from going back to the shared
    // default's: the value is the default's, the revision is the
    // organization's.
    private ParameterResponseDto toResponse(GlobalParameter parameter, OrganizationParameter override,
                                            OrganizationParameterHistory latestRevision) {
        ParameterResponseDto response = parameterMapper.toDto(parameter);
        if (override != null) {
            response.setValue(override.getValue());
            response.setVersion(override.getVersion());
            response.setUpdatedAt(override.getUpdatedAt());
        } else if (latestRevision != null && latestRevision.getVersion() > parameter.getVersion()) {
            response.setVersion(latestRevision.getVersion());
            response.setUpdatedAt(latestRevision.getUpdatedAt());
        }
        return response;
    }

    private GlobalParameter eventParameter(GlobalParameter definition, OrganizationParameter override) {
        return GlobalParameter.builder()
                .paramKey(definition.getParamKey())
                .value(override.getValue())
                .version(override.getVersion())
                .parameterType(definition.getParameterType())
                .updatedBy(override.getUpdatedBy())
                .updatedAt(override.getUpdatedAt())
                .build();
    }
}

package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.events.ParameterDefinitionCreatedPayloadDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterChangeRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterDefinitionService;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Implementation of {@link ParameterDefinitionService} (SL-02).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class ParameterDefinitionServiceImpl implements ParameterDefinitionService {

    /** Event type announced when a definition is created (S3-04). */
    public static final String DEFINITION_CREATED_EVENT_TYPE = AuditActions.PARAMETER_DEFINITION_CREATED;

    /** Aggregate type stored in the outbox row of the definition events. */
    public static final String AGGREGATE_TYPE = "ParameterDefinition";

    /** Version of the parameter value on creation. */
    private static final int INITIAL_VERSION = 1;

    /** Prefix reserved for manually-created organization parameters. */
    private static final String ORGANIZATION_KEY_PREFIX = "org.";

    /** Server-assigned owner for a free organization parameter. */
    private static final String ORGANIZATION_PARAMETER_OWNER = "T12_BACKOFFICE";

    /** Classification required for a free organization parameter. */
    private static final String ORGANIZATION_PARAMETER_TYPE = "COURSE";

    /** Role recorded for admin changes. */
    private static final String ACTOR_ROLE_ADMIN = "ADMIN";

    /** Scope of a definition whose value no organization may change. */
    private static final String SCOPE_PLATFORM = "PLATFORM";

    /** Scope of a definition each organization may override. */
    private static final String SCOPE_ORGANIZATION = "ORGANIZATION";

    /** Lifecycle status of a usable definition. */
    private static final String STATUS_ACTIVE = "ACTIVE";

    /** Error parameter naming the key, as it travels on the wire. */
    private static final String PARAM_KEY_FIELD = "param_key";

    /** Value types supported by the parameter validation strategies. */
    private static final Set<String> SUPPORTED_VALUE_TYPES = Set.of(
            "INTEGER", "DECIMAL", "BOOLEAN", "STRING", "OBJECT", "ARRAY");

    /** Owners accepted by the platform definition route. */
    private static final Set<String> SUPPORTED_OWNERS = Set.of(
            "T01_USERS", "T02_COURSES", "T03_CHALLENGES", "T05_PRACTICES", "T07_LLM",
            "T08_ACCOUNTING", "T09_MARKET", "T10_ROADMAP", "T12_BACKOFFICE");

    /** Constraint serializing concurrent creation of a shared definition. */
    private static final String DEFINITION_PRIMARY_KEY = "parameter_definition_pkey";

    /** Persists assigned identifiers without merge or overwrite. */
    private final EntityManager entityManager;

    /**
     * Repository for accessing parameter definitions metadata.
     */
    private final ParameterDefinitionRepository parameterDefinitionRepository;

    /** Stores or describes parameterCapabilityRepository. */
    private final ParameterCapabilityRepository parameterCapabilityRepository;

    /** Metadata for organization-owned definitions. */
    private final OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    /** Current organization values. */
    private final OrganizationParameterRepository organizationParameterRepository;

    /** Immutable organization value history. */
    private final OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    /**
     * Repository for accessing runtime global parameter entities.
     */
    private final GlobalParameterRepository globalParameterRepository;

    /**
     * Repository for writing immutable parameter history audits.
     */
    private final GlobalParameterHistoryRepository globalParameterHistoryRepository;

    /**
     * Engine for validating parameter candidate values against defined rules.
     */
    private final ParameterValidationService parameterValidationService;

    /**
     * Transactional outbox for the definition-created event.
     */
    private final DomainEventOutbox domainEventOutbox;

    /** Transactional change-event recorder. */
    private final ParameterChangeRecorder parameterChangeRecorder;

    /** Transactional administrative audit publisher. */
    private final AdministrativeAuditPublisher administrativeAuditPublisher;

    /** Append-only audit entries sharing the caller transaction. */
    private final AuditRecorder auditRecorder;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ParameterDefinitionResponseDto createDefinition(ParameterDefinitionRequestDto request, String actorId) {
        Optional<UUID> organizationId = OrganizationContext.organizationOrGlobalForService();
        if (organizationId.isPresent()) {
            return createOrganizationDefinition(request, actorId, organizationId.get());
        }
        OrganizationContext.requirePlatformContext();
        return createPlatformDefinition(request, actorId);
    }

    private ParameterDefinitionResponseDto createPlatformDefinition(ParameterDefinitionRequestDto request,
                                                                    String actorId) {
        String key = request.getParamKey().trim();
        String owner = requireSupportedOwner(request.getOwnerMicroservice());
        if (key.startsWith(ORGANIZATION_KEY_PREFIX)) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.CAPABILITY_MISMATCH,
                    Map.of(PARAM_KEY_FIELD, key), "The org. prefix is reserved for organization parameters");
        }

        ParameterCapability offeredCapability = parameterCapabilityRepository
                .findByOwnerMicroserviceAndParamKey(owner, key)
                .filter(capability -> "OFFERED".equals(capability.getStatus())).orElse(null);
        if (offeredCapability != null && (!offeredCapability.getValueType().equals(request.getValueType())
                || !Objects.equals(offeredCapability.getValidationRules(), request.getValidationRules()))) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.CAPABILITY_MISMATCH,
                    Map.of(PARAM_KEY_FIELD, key), "Parameter definition does not match the offered capability");
        }

        if (parameterDefinitionRepository.existsById(key) || globalParameterRepository.existsByParamKey(key)) {
            throw new BackofficeException(HttpStatus.CONFLICT, "Parameter definition already exists: " + key);
        }

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);

        ParameterDefinition transientDef = ParameterDefinition.builder()
                .paramKey(key)
                .name(request.getName().trim())
                .description(request.getDescription())
                .ownerMicroservice(owner)
                .parameterType(request.getParameterType())
                .valueType(request.getValueType())
                .validationRules(request.getValidationRules())
                .defaultValue(request.getDefaultValue())
                .scope(platformDefinitionScope(offeredCapability))
                .status(STATUS_ACTIVE)
                .origin(offeredCapability == null ? "MANUAL" : "DECLARED")
                .createdAt(nowUtc)
                .createdBy(actorId != null && !actorId.isBlank() ? actorId : "SYSTEM")
                .build();

        // Validate that the factory default value conforms to its own declared rules
        parameterValidationService.validateOrThrow(transientDef, request.getDefaultValue());

        ParameterDefinition saved;
        try {
            saved = transientDef;
            entityManager.persist(saved);
            parameterDefinitionRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateDefinitionKey(exception)) {
                throw new BackofficeException(HttpStatus.CONFLICT, BackofficeErrorCode.CONFLICT,
                        Map.of(PARAM_KEY_FIELD, key), "Parameter definition already exists: " + key, exception);
            }
            throw exception;
        }

        // Keep global_parameter and its history in sync with the new definition
        GlobalParameter globalParam = GlobalParameter.builder()
                .paramKey(key)
                .name(saved.getName())
                .description(saved.getDescription())
                .value(saved.getDefaultValue())
                .version(INITIAL_VERSION)
                .status("CONFIRMED")
                .valueType(saved.getValueType())
                .consumers(extractShortConsumer(saved.getOwnerMicroservice()))
                .parameterType(saved.getParameterType())
                .updatedBy(saved.getCreatedBy())
                .updatedAt(saved.getCreatedAt())
                .build();
        globalParameterRepository.save(globalParam);

        GlobalParameterHistory initialHistory = GlobalParameterHistory.builder()
                .paramKey(key)
                .value(saved.getDefaultValue())
                .version(INITIAL_VERSION)
                .reason("Initial dynamic parameter definition creation")
                .updatedBy(saved.getCreatedBy())
                .updatedAt(saved.getCreatedAt())
                .build();
        globalParameterHistoryRepository.save(initialHistory);

        appendDefinitionCreatedEvent(saved, null);

        return enrich(saved);
    }

    private ParameterDefinitionResponseDto createOrganizationDefinition(ParameterDefinitionRequestDto request,
                                                                         String actorId, UUID organizationId) {
        String key = request.getParamKey().trim();
        OrganizationShape shape = key.startsWith(ORGANIZATION_KEY_PREFIX)
                ? manualOrganizationShape(request, key) : declaredOrganizationShape(request, key);
        Optional<OrganizationParameterDefinition> existing = requireFreeOrganizationKey(organizationId, key);
        ParameterCapability capability = shape.capability();
        String owner = shape.owner();
        String origin = shape.origin();
        // Type and rules: from the request for org.*, from the capability otherwise.
        String parameterType = capability == null ? ORGANIZATION_PARAMETER_TYPE : capability.getParameterType();
        String valueType = capability == null ? request.getValueType() : capability.getValueType();
        Object validationRules = capability == null ? request.getValidationRules() : capability.getValidationRules();
        int version = organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(organizationId, key)
                .map(OrganizationParameterHistory::getVersion).orElse(0) + 1;

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        String creator = actorId != null && !actorId.isBlank() ? actorId : "SYSTEM";
        ParameterDefinition validationDefinition = ParameterDefinition.builder()
                .paramKey(key)
                .name(request.getName().trim())
                .description(request.getDescription())
                .ownerMicroservice(owner)
                .parameterType(parameterType)
                .valueType(valueType)
                .validationRules(validationRules)
                .defaultValue(request.getDefaultValue())
                .scope(SCOPE_ORGANIZATION)
                .status(STATUS_ACTIVE)
                .origin(origin)
                .createdAt(nowUtc)
                .createdBy(creator)
                .build();
        parameterValidationService.validateOrThrow(validationDefinition, request.getDefaultValue());

        OrganizationParameterDefinition organizationDefinition = existing.orElseGet(OrganizationParameterDefinition::new);
        organizationDefinition.setOrganizationId(organizationId);
        organizationDefinition.setParamKey(key);
        organizationDefinition.setName(request.getName().trim());
        organizationDefinition.setDescription(request.getDescription());
        organizationDefinition.setOwnerMicroservice(owner);
        organizationDefinition.setParameterType(parameterType);
        organizationDefinition.setValueType(valueType);
        organizationDefinition.setValidationRules(validationRules);
        organizationDefinition.setDefaultValue(request.getDefaultValue());
        organizationDefinition.setStatus(STATUS_ACTIVE);
        organizationDefinition.setOrigin(origin);
        organizationDefinition.setCreatedAt(nowUtc);
        organizationDefinition.setCreatedBy(creator);
        OrganizationParameterDefinition saved = organizationParameterDefinitionRepository.save(organizationDefinition);
        organizationParameterRepository.save(OrganizationParameter.builder()
                .organizationId(organizationId)
                .paramKey(key)
                .value(request.getDefaultValue())
                .version(version)
                .updatedBy(creator)
                .updatedAt(nowUtc)
                .build());
        String creationReason = existing.isPresent() ? "Organization parameter definition reactivated"
                : "Initial organization parameter definition creation";
        organizationParameterHistoryRepository.save(OrganizationParameterHistory.builder()
                .organizationId(organizationId)
                .paramKey(key)
                .value(request.getDefaultValue())
                .version(version)
                .reason(creationReason)
                .updatedBy(creator)
                .updatedAt(nowUtc)
                .build());

        GlobalParameter changeEvent = GlobalParameter.builder()
                .paramKey(key)
                .name(saved.getName())
                .description(saved.getDescription())
                .value(saved.getDefaultValue())
                .version(version)
                .status("CONFIRMED")
                .valueType(saved.getValueType())
                .consumers(extractShortConsumer(saved.getOwnerMicroservice()))
                .parameterType(saved.getParameterType())
                .updatedBy(creator)
                .updatedAt(nowUtc)
                .build();
        parameterChangeRecorder.record(changeEvent, null, organizationId);
        // Consumers such as Courses learn of the new key only from this event
        // (its cache is per organization).
        appendDefinitionCreatedEvent(validationDefinition, organizationId);
        administrativeAuditPublisher.publish(AdministrativeAuditEventDto.builder()
                .action(AuditActions.PARAMETER_DEFINITION_CREATED)
                .target("OrganizationParameterDefinition")
                .targetKey(key)
                .newValue(Map.of("organization_id", organizationId.toString(), "default_value",
                        request.getDefaultValue()))
                .actorId(creator)
                .actorRole(ACTOR_ROLE_ADMIN)
                .build(), organizationId);
        auditRecorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .eventType(AuditActions.PARAMETER_DEFINITION_CREATED)
                .entityType(AuditEntityTypes.PARAMETER_DEFINITION)
                .entityKey(key).entityLabel(saved.getName())
                .actorId(creator).actorRole(ACTOR_ROLE_ADMIN)
                .actorKind(AdministrativeAuditActorKind.resolve(creator))
                .newValue(definitionSnapshot(saved)).reason(creationReason)
                .build());
        return enrich(saved, capability);
    }

    /** Captures the definition fields at creation, including nullable metadata.
     * @param definition newly saved organization definition
     * @return plain snapshot matching the legacy creation entry
     */
    private Map<String, Object> definitionSnapshot(OrganizationParameterDefinition definition) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(PARAM_KEY_FIELD, definition.getParamKey());
        fields.put("name", definition.getName());
        fields.put("description", definition.getDescription());
        fields.put("owner_microservice", definition.getOwnerMicroservice());
        fields.put("parameter_type", definition.getParameterType());
        fields.put("value_type", definition.getValueType());
        fields.put("validation_rules", definition.getValidationRules());
        fields.put("default_value", definition.getDefaultValue());
        fields.put("status", definition.getStatus());
        return fields;
    }

    /**
     * Owner, origin and capability of an organization definition.
     *
     * @param owner owning microservice
     * @param origin MANUAL or DECLARED
     * @param capability paired capability, or null for an org. key
     */
    private record OrganizationShape(String owner, String origin, ParameterCapability capability) {
    }

    /**
     * Checks a free org.* key: COURSE, server-owned and of a supported type.
     *
     * @param request creation request
     * @param key trimmed key
     * @return the shape of the definition
     */
    private OrganizationShape manualOrganizationShape(ParameterDefinitionRequestDto request, String key) {
        if (!key.matches("^org\\.[a-zA-Z0-9][a-zA-Z0-9_.-]*$")) {
            throw capabilityMismatch(key, "Organization parameter keys must start with org. and a name");
        }
        if (request.getOwnerMicroservice() != null
                && !ORGANIZATION_PARAMETER_OWNER.equals(request.getOwnerMicroservice().trim())) {
            throw capabilityMismatch(key, "Organization-owned parameters must use the server-owned owner");
        }
        if (!ORGANIZATION_PARAMETER_TYPE.equals(request.getParameterType())) {
            throw capabilityMismatch(key, "Organization-owned parameters must be classified as COURSE");
        }
        if (!SUPPORTED_VALUE_TYPES.contains(request.getValueType())) {
            throw capabilityMismatch(key, "Organization parameter value_type is not supported");
        }
        return new OrganizationShape(ORGANIZATION_PARAMETER_OWNER, "MANUAL", null);
    }

    /**
     * Checks a key against the offered ORGANIZATION capability it must match.
     *
     * @param request creation request
     * @param key trimmed key
     * @return the shape declared by the capability
     */
    private OrganizationShape declaredOrganizationShape(ParameterDefinitionRequestDto request, String key) {
        String owner = requireSupportedOwner(request.getOwnerMicroservice());
        ParameterCapability capability = parameterCapabilityRepository
                .findByOwnerMicroserviceAndParamKey(owner, key)
                .filter(entry -> "OFFERED".equals(entry.getStatus())).orElse(null);
        if (capability == null || SCOPE_PLATFORM.equals(capability.getScope())) {
            throw capabilityMismatch(key, "An organization definition requires an offered organization capability");
        }
        if (!Objects.equals(capability.getValueType(), request.getValueType())
                || !Objects.equals(capability.getValidationRules(), request.getValidationRules())
                || !Objects.equals(capability.getParameterType(), request.getParameterType())) {
            throw capabilityMismatch(key, "Parameter definition does not match the offered capability");
        }
        return new OrganizationShape(owner, "DECLARED", capability);
    }

    /**
     * Rejects a key the platform defines (a shadow would skip the PLATFORM guard)
     * or the organization already uses.
     * @param organizationId owning organization
     * @param key trimmed key
     * @return the deprecated definition to reactivate, or empty
     */
    private Optional<OrganizationParameterDefinition> requireFreeOrganizationKey(UUID organizationId, String key) {
        if (parameterDefinitionRepository.existsById(key)) {
            throw new BackofficeException(HttpStatus.CONFLICT, BackofficeErrorCode.CONFLICT,
                    Map.of(PARAM_KEY_FIELD, key),
                    "Parameter " + key + " is a platform definition: override its value instead");
        }
        // A deprecated definition is reactivated in place and keeps its history.
        Optional<OrganizationParameterDefinition> existing = organizationParameterDefinitionRepository
                .findByOrganizationIdAndParamKey(organizationId, key);
        if (existing.filter(definition -> STATUS_ACTIVE.equals(definition.getStatus())).isPresent()
                || organizationParameterRepository.findByOrganizationIdAndParamKey(organizationId, key).isPresent()) {
            throw new BackofficeException(HttpStatus.CONFLICT, "Parameter definition already exists: " + key);
        }
        return existing;
    }

    private static BackofficeException capabilityMismatch(String key, String detail) {
        return new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.CAPABILITY_MISMATCH,
                Map.of(PARAM_KEY_FIELD, key), detail);
    }

    private static boolean isDuplicateDefinitionKey(Throwable failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation
                    && DEFINITION_PRIMARY_KEY.equals(violation.getConstraintName())) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<ParameterDefinitionResponseDto> getAllDefinitions() {
        // One query for every capability instead of one per definition.
        Map<String, ParameterCapability> capabilities = parameterCapabilityRepository.findAll().stream()
                .collect(Collectors.toMap(capability -> capabilityKey(capability.getOwnerMicroservice(),
                        capability.getParamKey()), capability -> capability, (first, second) -> first));
        Map<String, ParameterDefinitionResponseDto> definitions = new TreeMap<>();
        parameterDefinitionRepository.findAll().stream()
                .map(definition -> enrich(definition, capabilities.get(capabilityKey(
                        definition.getOwnerMicroservice(), definition.getParamKey()))))
                .forEach(definition -> definitions.put(definition.getParamKey(), definition));
        OrganizationContext.organizationOrGlobalForService().ifPresent(organizationId ->
                organizationParameterDefinitionRepository.findAllByOrganizationIdOrderByParamKeyAsc(organizationId)
                        .stream().map(definition -> enrich(definition, capabilities.get(capabilityKey(
                                definition.getOwnerMicroservice(), definition.getParamKey()))))
                        .forEach(definition -> definitions.put(definition.getParamKey(), definition)));
        return List.copyOf(definitions.values());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public ParameterDefinitionResponseDto getDefinitionByKey(String paramKey) {
        Optional<UUID> organizationId = OrganizationContext.organizationOrGlobalForService();
        if (organizationId.isPresent()) {
            Optional<OrganizationParameterDefinition> organizationDefinition =
                    organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(
                            organizationId.get(), paramKey);
            if (organizationDefinition.isPresent()) {
                return enrich(organizationDefinition.get());
            }
        }
        ParameterDefinition definition = parameterDefinitionRepository.findById(paramKey)
                .orElseThrow(() -> new ParameterNotFoundException(paramKey));
        return enrich(definition);
    }

    /**
     * Stores the PARAMETER_DEFINITION_CREATED event in the outbox, inside the
     * creation transaction, keyed by the parameter key.
     *
     * @param saved definition just persisted
     * @param organizationId owning organization, or null for a platform one
     */
    private void appendDefinitionCreatedEvent(ParameterDefinition saved, UUID organizationId) {
        ParameterDefinitionCreatedPayloadDto payload = ParameterDefinitionCreatedPayloadDto.builder()
                .paramKey(saved.getParamKey())
                .name(saved.getName())
                .description(saved.getDescription())
                .ownerMicroservice(saved.getOwnerMicroservice())
                .parameterType(saved.getParameterType())
                .valueType(saved.getValueType())
                .validationRules(saved.getValidationRules())
                .defaultValue(saved.getDefaultValue())
                .status(saved.getStatus())
                .version(INITIAL_VERSION)
                .createdAt(saved.getCreatedAt().truncatedTo(ChronoUnit.SECONDS).toInstant(ZoneOffset.UTC).toString())
                .createdBy(saved.getCreatedBy())
                .build();

        domainEventOutbox.append(OutboxEventRequestDto.builder()
                .aggregateType(AGGREGATE_TYPE)
                .aggregateId(saved.getParamKey())
                .partitionKey(saved.getParamKey())
                .eventType(DEFINITION_CREATED_EVENT_TYPE)
                .organizationId(organizationId)
                .payload(payload)
                .build());
    }

    private String extractShortConsumer(String owner) {
        if (owner == null) {
            return null;
        }
        int idx = owner.indexOf('_');
        return idx > 0 ? owner.substring(0, idx) : owner;
    }

    private ParameterDefinitionResponseDto mapToDto(ParameterDefinition entity) {
        return ParameterDefinitionResponseDto.builder()
                .paramKey(entity.getParamKey())
                .name(entity.getName())
                .description(entity.getDescription())
                .ownerMicroservice(entity.getOwnerMicroservice())
                .parameterType(entity.getParameterType())
                .valueType(entity.getValueType())
                .validationRules(entity.getValidationRules())
                .defaultValue(entity.getDefaultValue())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .createdBy(entity.getCreatedBy())
                .origin(entity.getOrigin())
                .scope(entity.getScope() == null ? SCOPE_PLATFORM : entity.getScope())
                .build();
    }

    private ParameterDefinitionResponseDto enrich(ParameterDefinition definition) {
        return enrich(definition, parameterCapabilityRepository.findByOwnerMicroserviceAndParamKey(
                definition.getOwnerMicroservice(), definition.getParamKey()).orElse(null));
    }

    private ParameterDefinitionResponseDto enrich(ParameterDefinition definition, ParameterCapability capability) {
        ParameterDefinitionResponseDto response = mapToDto(definition);
        response.setDynamic(!definition.getParamKey().startsWith("PAR-") && !definition.getParamKey().startsWith("SYS-"));
        response.setDrift(false);
        if (capability != null) {
            response.setReadiness(capability.getReadiness());
            response.setDrift(capability.isDrift());
        }
        return response;
    }

    private ParameterDefinitionResponseDto enrich(OrganizationParameterDefinition definition) {
        ParameterCapability capability = parameterCapabilityRepository
                .findByOwnerMicroserviceAndParamKey(definition.getOwnerMicroservice(), definition.getParamKey())
                .orElse(null);
        return enrich(definition, capability);
    }

    private ParameterDefinitionResponseDto enrich(OrganizationParameterDefinition definition,
                                                  ParameterCapability capability) {
        ParameterDefinitionResponseDto response = ParameterDefinitionResponseDto.builder()
                .paramKey(definition.getParamKey())
                .name(definition.getName())
                .description(definition.getDescription())
                .ownerMicroservice(definition.getOwnerMicroservice())
                .scope(SCOPE_ORGANIZATION)
                .parameterType(definition.getParameterType())
                .valueType(definition.getValueType())
                .validationRules(definition.getValidationRules())
                .defaultValue(definition.getDefaultValue())
                .status(definition.getStatus())
                .createdAt(definition.getCreatedAt())
                .createdBy(definition.getCreatedBy())
                .origin(definition.getOrigin())
                .dynamic(true)
                .drift(false)
                .build();
        if (capability != null) {
            response.setReadiness(capability.getReadiness());
            response.setDrift(capability.isDrift());
        }
        return response;
    }

    /**
     * Scope a capability declares, or ORGANIZATION for a manual definition, the
     * way V167 classifies the seeded PAR keys.
     * @param capability paired capability, or null for a manual definition
     * @return PLATFORM or ORGANIZATION
     */
    private static String platformDefinitionScope(ParameterCapability capability) {
        if (capability == null || capability.getScope() == null) {
            return SCOPE_ORGANIZATION;
        }
        return capability.getScope();
    }

    private String requireSupportedOwner(String owner) {
        if (owner == null || !SUPPORTED_OWNERS.contains(owner.trim())) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.CAPABILITY_MISMATCH,
                    Map.of(), "owner_microservice must identify a supported microservice");
        }
        return owner.trim();
    }

    private static String capabilityKey(String owner, String paramKey) {
        return owner + "|" + paramKey;
    }
}

package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.events.ParameterDefinitionCreatedPayloadDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterChangeRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterDefinitionServiceImpl Tests")
class ParameterDefinitionServiceImplTest {

    @Mock
    private ParameterDefinitionRepository parameterDefinitionRepository;

    @Mock
    private ParameterCapabilityRepository parameterCapabilityRepository;

    @Mock
    private OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    @Mock
    private OrganizationParameterRepository organizationParameterRepository;

    @Mock
    private OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    @Mock
    private GlobalParameterRepository globalParameterRepository;

    @Mock
    private GlobalParameterHistoryRepository globalParameterHistoryRepository;

    @Mock
    private ParameterValidationService parameterValidationService;

    @Mock
    private DomainEventOutbox domainEventOutbox;

    @Mock
    private ParameterChangeRecorder parameterChangeRecorder;

    @Mock
    private AdministrativeAuditPublisher administrativeAuditPublisher;

    /** Transactional audit entry boundary. */
    @Mock
    private AuditRecorder auditRecorder;

    @Mock
    private EntityManager entityManager;

    private ParameterDefinitionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ParameterDefinitionServiceImpl(
                entityManager,
                parameterDefinitionRepository,
                parameterCapabilityRepository,
                organizationParameterDefinitionRepository,
                organizationParameterRepository,
                organizationParameterHistoryRepository,
                globalParameterRepository,
                globalParameterHistoryRepository,
                parameterValidationService,
                domainEventOutbox,
                parameterChangeRecorder,
                administrativeAuditPublisher,
                auditRecorder
        );
    }

    @Test
    @DisplayName("createDefinition creates an organization-owned org key without a client owner")
    void createDefinition_organizationRequest_createsScopedDefinition() {
        // GIVEN
        MockHttpServletRequest http = new MockHttpServletRequest();
        http.addHeader("X-Organization-Id", "10000000-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(http));
        try {
            ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                    .paramKey("org.course.label").name("Course label").parameterType("COURSE")
                    .valueType("STRING").defaultValue("Intro").build();
            when(organizationParameterDefinitionRepository.save(any(OrganizationParameterDefinition.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(organizationParameterRepository.findByOrganizationIdAndParamKey(any(), eq("org.course.label")))
                    .thenReturn(Optional.empty());
            when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(any(),
                    eq("org.course.label"))).thenReturn(Optional.empty());

            // WHEN
            ParameterDefinitionResponseDto response = service.createDefinition(request, "admin-user");

            // THEN
            assertEquals("ORGANIZATION", response.getScope());
            assertEquals("T12_BACKOFFICE", response.getOwnerMicroservice());
            verify(organizationParameterDefinitionRepository).save(any(OrganizationParameterDefinition.class));
            verify(organizationParameterRepository).save(any(OrganizationParameter.class));
            verify(organizationParameterHistoryRepository).save(any(OrganizationParameterHistory.class));
            verify(parameterChangeRecorder).record(any(GlobalParameter.class), eq(null), any());
            verify(administrativeAuditPublisher).publish(any(), any());
            ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
            verify(auditRecorder).record(record.capture());
            AuditRecord entry = record.getValue();
            assertEquals(http.getHeader("X-Organization-Id"), entry.getOrganizationId().toString());
            assertEquals(AuditActions.PARAMETER_DEFINITION_CREATED, entry.getEventType());
            assertEquals(AuditEntityTypes.PARAMETER_DEFINITION, entry.getEntityType());
            assertEquals("org.course.label", entry.getEntityKey());
            assertEquals("Course label", entry.getEntityLabel());
            assertEquals("admin-user", entry.getActorId());
            assertEquals("ADMIN", entry.getActorRole());
            assertEquals(AuditActorKind.PERSON, entry.getActorKind());
            assertNull(entry.getActorName());
            assertNull(entry.getOldValue());
            Map<String, Object> expected = new LinkedHashMap<>();
            expected.put("param_key", "org.course.label");
            expected.put("name", "Course label");
            expected.put("description", null);
            expected.put("owner_microservice", "T12_BACKOFFICE");
            expected.put("parameter_type", "COURSE");
            expected.put("value_type", "STRING");
            expected.put("validation_rules", null);
            expected.put("default_value", "Intro");
            expected.put("status", "ACTIVE");
            assertEquals(expected, entry.getNewValue());
            assertEquals("Initial organization parameter definition creation", entry.getReason());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("createDefinition pairs an organization definition with an offered organization capability")
    void createDefinition_organizationCapability_createsScopedDefinition() {
        // GIVEN
        MockHttpServletRequest requestContext = new MockHttpServletRequest();
        requestContext.addHeader("X-Organization-Id", "10000000-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(requestContext));
        try {
            Map<String, Object> rules = Map.of("min", 1, "max", 10);
            ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                    .paramKey("t10.course.limit").name("Course limit").ownerMicroservice("T10_ROADMAP")
                    .parameterType("COURSE").valueType("INTEGER").validationRules(rules).defaultValue(5).build();
            ParameterCapability capability = ParameterCapability.builder().ownerMicroservice("T10_ROADMAP")
                    .paramKey("t10.course.limit").parameterType("COURSE").valueType("INTEGER")
                    .validationRules(rules).scope("ORGANIZATION").status("OFFERED").build();
            when(parameterCapabilityRepository.findByOwnerMicroserviceAndParamKey(
                    "T10_ROADMAP", "t10.course.limit")).thenReturn(Optional.of(capability));
            when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(any(),
                    eq("t10.course.limit"))).thenReturn(Optional.empty());
            when(organizationParameterRepository.findByOrganizationIdAndParamKey(any(),
                    eq("t10.course.limit"))).thenReturn(Optional.empty());
            when(organizationParameterDefinitionRepository.save(any(OrganizationParameterDefinition.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));

            // WHEN
            ParameterDefinitionResponseDto result = service.createDefinition(request, "admin-user");

            // THEN
            assertEquals("ORGANIZATION", result.getScope());
            assertEquals("DECLARED", result.getOrigin());
            verify(organizationParameterDefinitionRepository).save(any(OrganizationParameterDefinition.class));
            verify(globalParameterRepository, never()).save(any());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("createDefinition rejects a PLATFORM capability in organization context")
    void createDefinition_platformCapability_rejectsOrganizationCreation() {
        // GIVEN
        MockHttpServletRequest requestContext = new MockHttpServletRequest();
        requestContext.addHeader("X-Organization-Id", "10000000-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(requestContext));
        try {
            ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                    .paramKey("t10.platform.limit").name("Platform limit").ownerMicroservice("T10_ROADMAP")
                    .parameterType("COURSE").valueType("INTEGER").defaultValue(5).build();
            ParameterCapability capability = ParameterCapability.builder().ownerMicroservice("T10_ROADMAP")
                    .paramKey("t10.platform.limit").parameterType("COURSE").valueType("INTEGER")
                    .scope("PLATFORM").status("OFFERED").build();
            when(parameterCapabilityRepository.findByOwnerMicroserviceAndParamKey(
                    "T10_ROADMAP", "t10.platform.limit")).thenReturn(Optional.of(capability));

            // WHEN / THEN
            assertThrows(BackofficeException.class, () -> service.createDefinition(request, "admin-user"));
            verify(organizationParameterDefinitionRepository, never()).save(any());
            verify(globalParameterRepository, never()).save(any());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("createDefinition should save definition and sync global parameter on happy path")
    void createDefinition_validRequest_savesAndReturnsDto() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .description("Limit of units")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .validationRules(null)
                .defaultValue(50)
                .build();

        when(parameterDefinitionRepository.existsById("t10.unit.limit")).thenReturn(false);
        when(globalParameterRepository.existsByParamKey("t10.unit.limit")).thenReturn(false);

        ParameterDefinition savedEntity = ParameterDefinition.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .description("Limit of units")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .validationRules(null)
                .defaultValue(50)
                .status("ACTIVE")
                .createdAt(LocalDateTime.now())
                .createdBy("admin-user")
                .build();

        persistFixture(savedEntity);

        // WHEN
        ParameterDefinitionResponseDto response = service.createDefinition(request, "admin-user");

        // THEN
        assertNotNull(response);
        assertEquals("t10.unit.limit", response.getParamKey());
        assertEquals("ACTIVE", response.getStatus());
        assertEquals(50, response.getDefaultValue());

        verify(parameterValidationService).validateOrThrow(any(ParameterDefinition.class), eq(50));
        verify(entityManager).persist(any(ParameterDefinition.class));
        verify(globalParameterRepository).save(any(GlobalParameter.class));
        verify(globalParameterHistoryRepository).save(any(GlobalParameterHistory.class));
        verify(domainEventOutbox).append(any(OutboxEventRequestDto.class));
    }

    @Test
    @DisplayName("createDefinition should append a PARAMETER_DEFINITION_CREATED event keyed by param_key")
    void createDefinition_validRequest_appendsDefinitionCreatedEventKeyedByParamKey() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(50)
                .build();
        LocalDateTime createdAt = LocalDateTime.of(2026, 10, 16, 12, 0, 0);
        ParameterDefinition savedEntity = ParameterDefinition.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .description("Limit of units")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .validationRules(Map.of("min", 1, "max", 500))
                .defaultValue(50)
                .status("ACTIVE")
                .createdAt(createdAt)
                .createdBy("admin-user")
                .build();
        when(parameterDefinitionRepository.existsById("t10.unit.limit")).thenReturn(false);
        persistFixture(savedEntity);
        ArgumentCaptor<OutboxEventRequestDto> captor = ArgumentCaptor.forClass(OutboxEventRequestDto.class);

        // WHEN
        service.createDefinition(request, "admin-user");

        // THEN
        verify(domainEventOutbox).append(captor.capture());
        OutboxEventRequestDto event = captor.getValue();
        assertEquals("PARAMETER_DEFINITION_CREATED", event.getEventType());
        assertEquals("ParameterDefinition", event.getAggregateType());
        assertEquals("t10.unit.limit", event.getAggregateId());
        assertEquals("t10.unit.limit", event.getPartitionKey());
        ParameterDefinitionCreatedPayloadDto payload = (ParameterDefinitionCreatedPayloadDto) event.getPayload();
        assertEquals("t10.unit.limit", payload.getParamKey());
        assertEquals("Unit limit", payload.getName());
        assertEquals("Limit of units", payload.getDescription());
        assertEquals("T10_ROADMAP", payload.getOwnerMicroservice());
        assertEquals("COURSE", payload.getParameterType());
        assertEquals("INTEGER", payload.getValueType());
        assertEquals(Map.of("min", 1, "max", 500), payload.getValidationRules());
        assertEquals(50, payload.getDefaultValue());
        assertEquals("ACTIVE", payload.getStatus());
        assertEquals(1, payload.getVersion());
        assertEquals("2026-10-16T12:00:00Z", payload.getCreatedAt());
        assertEquals("admin-user", payload.getCreatedBy());
    }

    @Test
    @DisplayName("createDefinition should propagate the failure when the outbox append fails so the transaction rolls back")
    void createDefinition_outboxAppendFails_propagatesException() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(50)
                .build();
        ParameterDefinition savedEntity = ParameterDefinition.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(50)
                .status("ACTIVE")
                .createdAt(LocalDateTime.of(2026, 10, 16, 12, 0, 0))
                .createdBy("admin-user")
                .build();
        when(parameterDefinitionRepository.existsById("t10.unit.limit")).thenReturn(false);
        persistFixture(savedEntity);
        doThrow(new IllegalStateException("outbox down")).when(domainEventOutbox).append(any());

        // WHEN
        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> service.createDefinition(request, "admin-user")
        );

        // THEN
        assertEquals("outbox down", ex.getMessage());
    }

    @Test
    @DisplayName("createDefinition should throw Conflict when key already exists")
    void createDefinition_keyAlreadyExists_throwsConflict() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(50)
                .build();

        when(parameterDefinitionRepository.existsById("t10.unit.limit")).thenReturn(true);

        // WHEN
        BackofficeException ex = assertThrows(
                BackofficeException.class,
                () -> service.createDefinition(request, "admin-user")
        );

        // THEN
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(entityManager, never()).persist(any());
        verify(globalParameterRepository, never()).save(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("createDefinition should throw Conflict and emit no event when the key already exists as a global parameter")
    void createDefinition_keyExistsAsGlobalParameter_throwsConflictWithoutEvent() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(50)
                .build();

        when(parameterDefinitionRepository.existsById("t10.unit.limit")).thenReturn(false);
        when(globalParameterRepository.existsByParamKey("t10.unit.limit")).thenReturn(true);

        // WHEN
        BackofficeException ex = assertThrows(
                BackofficeException.class,
                () -> service.createDefinition(request, "admin-user")
        );

        // THEN
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(entityManager, never()).persist(any());
        verify(globalParameterRepository, never()).save(any());
        verify(globalParameterHistoryRepository, never()).save(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("createDefinition should fail when default value breaks validation rules")
    void createDefinition_invalidDefaultValue_throwsException() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.unit.limit")
                .name("Unit limit")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(-5)
                .build();

        when(parameterDefinitionRepository.existsById("t10.unit.limit")).thenReturn(false);
        doThrow(new InvalidParameterValueException("Value must be positive"))
                .when(parameterValidationService).validateOrThrow(any(ParameterDefinition.class), eq(-5));

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> service.createDefinition(request, "admin-user")
        );

        // THEN
        assertEquals("Value must be positive", ex.getMessage());
        verify(entityManager, never()).persist(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("getAllDefinitions should return all mapped definitions")
    void getAllDefinitions_returnsAllDtos() {
        // GIVEN
        ParameterDefinition def1 = ParameterDefinition.builder().paramKey("PAR-01").name("Name 1").build();
        ParameterDefinition def2 = ParameterDefinition.builder().paramKey("PAR-02").name("Name 2").build();
        when(parameterDefinitionRepository.findAll()).thenReturn(List.of(def1, def2));

        // WHEN
        List<ParameterDefinitionResponseDto> result = service.getAllDefinitions();

        // THEN
        assertEquals(2, result.size());
        assertEquals("PAR-01", result.get(0).getParamKey());
        assertEquals("PAR-02", result.get(1).getParamKey());
    }

    @Test
    @DisplayName("getDefinitionByKey should return DTO when found")
    void getDefinitionByKey_existingKey_returnsDto() {
        // GIVEN
        ParameterDefinition def = ParameterDefinition.builder()
                .paramKey("PAR-01")
                .name("XP base")
                .build();
        when(parameterDefinitionRepository.findById("PAR-01")).thenReturn(Optional.of(def));

        // WHEN
        ParameterDefinitionResponseDto result = service.getDefinitionByKey("PAR-01");

        // THEN
        assertNotNull(result);
        assertEquals("PAR-01", result.getParamKey());
        assertEquals("XP base", result.getName());
    }

    @Test
    @DisplayName("getDefinitionByKey should throw ParameterNotFoundException when missing")
    void getDefinitionByKey_missingKey_throwsNotFound() {
        // GIVEN
        when(parameterDefinitionRepository.findById("PAR-99")).thenReturn(Optional.empty());

        // WHEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> service.getDefinitionByKey("PAR-99")
        );

        // THEN
        assertEquals("Parameter not found with key: PAR-99", ex.getMessage());
    }

    @Test
    @DisplayName("A concurrent duplicate definition is a conflict before dependent writes")
    void createDefinition_duplicatePrimaryKey_returnsConflict() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("dynamic.limit").name("Limit").ownerMicroservice("T10_ROADMAP")
                .valueType("INTEGER").defaultValue(5).build();
        DataIntegrityViolationException failure = new DataIntegrityViolationException("duplicate",
                new ConstraintViolationException("duplicate", new SQLException("duplicate", "23505"),
                        "parameter_definition_pkey"));
        doThrow(failure).when(parameterDefinitionRepository).flush();

        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class,
                () -> service.createDefinition(request, "platform-admin"));

        // THEN
        assertEquals(HttpStatus.CONFLICT.value(), exception.getStatusCode().value());
        assertEquals(BackofficeErrorCode.CONFLICT, exception.getErrorCode());
        assertEquals(Map.of("param_key", "dynamic.limit"), exception.getParams());
        assertEquals("Parameter definition already exists: dynamic.limit", exception.getMessage());
        verify(globalParameterRepository, never()).save(any());
        verify(globalParameterHistoryRepository, never()).save(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("Unrelated database integrity failures are not mislabeled as duplicate definitions")
    void createDefinition_otherConstraint_rethrowsOriginalFailure() {
        // GIVEN
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("dynamic.limit").name("Limit").ownerMicroservice("T10_ROADMAP")
                .valueType("INTEGER").defaultValue(5).build();
        DataIntegrityViolationException failure = new DataIntegrityViolationException("other constraint",
                new ConstraintViolationException("other", new SQLException("other", "23514"), "other_check"));
        doThrow(failure).when(entityManager).persist(any(ParameterDefinition.class));

        // WHEN
        DataIntegrityViolationException exception = assertThrows(DataIntegrityViolationException.class,
                () -> service.createDefinition(request, "platform-admin"));

        // THEN
        assertEquals(failure, exception);
        verify(globalParameterRepository, never()).save(any());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("createDefinition gives a manual platform definition ORGANIZATION scope so organizations can override it")
    void createDefinition_manualPlatformDefinition_isOrganizationScoped() {
        // GIVEN a platform request (no organization) without an offered capability
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.manual.limit").name("Manual limit").ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE").valueType("INTEGER").defaultValue(5).build();
        ArgumentCaptor<ParameterDefinition> persisted = ArgumentCaptor.forClass(ParameterDefinition.class);

        // WHEN
        ParameterDefinitionResponseDto response = service.createDefinition(request, "admin-user");

        // THEN
        verify(entityManager).persist(persisted.capture());
        assertEquals("ORGANIZATION", persisted.getValue().getScope());
        assertEquals("ORGANIZATION", response.getScope());
    }

    @Test
    @DisplayName("createDefinition keeps the PLATFORM scope a capability declares")
    void createDefinition_platformCapability_inheritsPlatformScope() {
        // GIVEN a platform request paired with a capability that declares PLATFORM
        ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                .paramKey("t10.platform.limit").name("Platform limit").ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE").valueType("INTEGER").defaultValue(5).build();
        ParameterCapability capability = ParameterCapability.builder().ownerMicroservice("T10_ROADMAP")
                .paramKey("t10.platform.limit").parameterType("COURSE").valueType("INTEGER")
                .scope("PLATFORM").status("OFFERED").build();
        when(parameterCapabilityRepository.findByOwnerMicroserviceAndParamKey("T10_ROADMAP", "t10.platform.limit"))
                .thenReturn(Optional.of(capability));
        ArgumentCaptor<ParameterDefinition> persisted = ArgumentCaptor.forClass(ParameterDefinition.class);

        // WHEN
        service.createDefinition(request, "admin-user");

        // THEN
        verify(entityManager).persist(persisted.capture());
        assertEquals("PLATFORM", persisted.getValue().getScope());
        assertEquals("DECLARED", persisted.getValue().getOrigin());
    }

    @Test
    @DisplayName("createDefinition rejects an organization definition that would shadow a platform definition")
    void createDefinition_organizationKeyOfPlatformDefinition_throwsConflictWithoutWrites() {
        // GIVEN an offered organization capability whose key the platform already defined
        MockHttpServletRequest requestContext = new MockHttpServletRequest();
        requestContext.addHeader("X-Organization-Id", "10000000-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(requestContext));
        try {
            ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                    .paramKey("t10.course.limit").name("Course limit").ownerMicroservice("T10_ROADMAP")
                    .parameterType("COURSE").valueType("INTEGER").defaultValue(5).build();
            ParameterCapability capability = ParameterCapability.builder().ownerMicroservice("T10_ROADMAP")
                    .paramKey("t10.course.limit").parameterType("COURSE").valueType("INTEGER")
                    .scope("ORGANIZATION").status("OFFERED").build();
            when(parameterCapabilityRepository.findByOwnerMicroserviceAndParamKey(
                    "T10_ROADMAP", "t10.course.limit")).thenReturn(Optional.of(capability));
            when(parameterDefinitionRepository.existsById("t10.course.limit")).thenReturn(true);

            // WHEN
            BackofficeException ex = assertThrows(BackofficeException.class,
                    () -> service.createDefinition(request, "admin-user"));

            // THEN
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
            assertEquals(BackofficeErrorCode.CONFLICT, ex.getErrorCode());
            verify(organizationParameterDefinitionRepository, never()).save(any());
            verify(organizationParameterRepository, never()).save(any());
            verify(parameterChangeRecorder, never()).record(any(), any(), any());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("createDefinition reactivates a deprecated organization definition with the next history version")
    void createDefinition_deprecatedOrganizationDefinition_isReactivatedWithNextVersion() {
        // GIVEN org.course.label was created (v1), changed (v2) and deprecated (v3) by this organization
        MockHttpServletRequest http = new MockHttpServletRequest();
        http.addHeader("X-Organization-Id", "10000000-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(http));
        try {
            ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                    .paramKey("org.course.label").name("Course label").parameterType("COURSE")
                    .valueType("STRING").defaultValue("Again").build();
            OrganizationParameterDefinition deprecated = new OrganizationParameterDefinition();
            deprecated.setParamKey("org.course.label");
            deprecated.setStatus("DEPRECATED");
            OrganizationParameterHistory lastRevision = OrganizationParameterHistory.builder()
                    .paramKey("org.course.label").version(3).build();
            when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(any(),
                    eq("org.course.label"))).thenReturn(Optional.of(deprecated));
            when(organizationParameterRepository.findByOrganizationIdAndParamKey(any(), eq("org.course.label")))
                    .thenReturn(Optional.empty());
            when(organizationParameterHistoryRepository.findTopByOrganizationIdAndParamKeyOrderByVersionDesc(any(),
                    eq("org.course.label"))).thenReturn(Optional.of(lastRevision));
            when(organizationParameterDefinitionRepository.save(any(OrganizationParameterDefinition.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            ArgumentCaptor<OrganizationParameter> value = ArgumentCaptor.forClass(OrganizationParameter.class);
            ArgumentCaptor<OrganizationParameterHistory> history =
                    ArgumentCaptor.forClass(OrganizationParameterHistory.class);

            // WHEN
            ParameterDefinitionResponseDto response = service.createDefinition(request, "admin-user");

            // THEN the same row is reactivated and the value continues the history at v4
            verify(organizationParameterDefinitionRepository).save(deprecated);
            assertEquals("ACTIVE", deprecated.getStatus());
            assertEquals("ACTIVE", response.getStatus());
            verify(organizationParameterRepository).save(value.capture());
            assertEquals(4, value.getValue().getVersion());
            assertEquals("Again", value.getValue().getValue());
            verify(organizationParameterHistoryRepository).save(history.capture());
            assertEquals(4, history.getValue().getVersion());
            assertEquals("Organization parameter definition reactivated", history.getValue().getReason());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("createDefinition still rejects an active organization definition with the same key")
    void createDefinition_activeOrganizationDefinition_throwsConflict() {
        // GIVEN
        MockHttpServletRequest http = new MockHttpServletRequest();
        http.addHeader("X-Organization-Id", "10000000-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(http));
        try {
            ParameterDefinitionRequestDto request = ParameterDefinitionRequestDto.builder()
                    .paramKey("org.course.label").name("Course label").parameterType("COURSE")
                    .valueType("STRING").defaultValue("Again").build();
            OrganizationParameterDefinition active = new OrganizationParameterDefinition();
            active.setParamKey("org.course.label");
            active.setStatus("ACTIVE");
            when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(any(),
                    eq("org.course.label"))).thenReturn(Optional.of(active));

            // WHEN
            BackofficeException ex = assertThrows(BackofficeException.class,
                    () -> service.createDefinition(request, "admin-user"));

            // THEN
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
            verify(organizationParameterDefinitionRepository, never()).save(any());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private void persistFixture(ParameterDefinition saved) {
        doAnswer(invocation -> {
            BeanUtils.copyProperties(saved, invocation.getArgument(0));
            return null;
        }).when(entityManager).persist(any(ParameterDefinition.class));
    }

}

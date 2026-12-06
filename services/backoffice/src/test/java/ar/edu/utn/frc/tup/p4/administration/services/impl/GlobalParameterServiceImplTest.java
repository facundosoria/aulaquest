package ar.edu.utn.frc.tup.p4.administration.services.impl;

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
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.mappers.GlobalParameterMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterChangeRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for GlobalParameterServiceImpl (US-01 T7 / T12)")
class GlobalParameterServiceImplTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    @Mock
    private GlobalParameterRepository globalParameterRepository;

    @Mock
    private OrganizationParameterRepository organizationParameterRepository;

    @Mock
    private GlobalParameterHistoryRepository globalParameterHistoryRepository;

    @Mock
    private OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    @Mock
    private OrganizationParameterDefinitionRepository organizationParameterDefinitionRepository;

    @Mock
    private IdempotencyKeyGuard idempotencyKeyGuard;

    @Mock
    private ParameterChangeRecorder parameterChangeRecorder;

    @Mock
    private AdministrativeAuditPublisher administrativeAuditPublisher;

    /** Transactional audit entry boundary. */
    @Mock
    private AuditRecorder auditRecorder;

    @Mock
    private ParameterValidationService parameterValidationService;

    @Mock
    private ParameterDefinitionRepository parameterDefinitionRepository;

    @Mock
    private ParameterCapabilityRepository parameterCapabilityRepository;

    @Spy
    private GlobalParameterMapper parameterMapper = new GlobalParameterMapper();

    @InjectMocks
    private GlobalParameterServiceImpl globalParameterService;

    private GlobalParameter sampleParameter;

    /** Verifies raw snapshots, reason normalization and actor classification.
     * @param actorId legacy actor identifier
     * @param principalType trusted Gateway principal type
     * @param kind expected origin
     */
    @ParameterizedTest
    @CsvSource(value = {"admin-1,user,PERSON", "service-1,service,SERVICE",
            "SYSTEM,user,SYSTEM", "SYSTEM_SEED,user,SYSTEM", "SYSTEM_JOB_1,user,SYSTEM",
            "NULL,user,SYSTEM", "'   ',user,SYSTEM", "SYSTEMATIC,user,PERSON"}, nullValues = "NULL")
    @DisplayName("Organization updates record raw values, trimmed reason and actor origin")
    void update_organizationAction_recordsAuditEntry(String actorId, String principalType, AuditActorKind kind) {
        // GIVEN
        MockHttpServletRequest http = new MockHttpServletRequest();
        http.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        http.addHeader("X-Principal-Type", principalType);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(http));
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("  tune  ").build();

        // WHEN
        globalParameterService.update("PAR-13", request, null, actorId);

        // THEN
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        AuditRecord entry = record.getValue();
        assertEquals(ORGANIZATION_ID, entry.getOrganizationId());
        assertEquals(AuditActions.PARAMETER_CHANGED, entry.getEventType());
        assertEquals(AuditEntityTypes.GLOBAL_PARAMETER, entry.getEntityType());
        assertEquals("PAR-13", entry.getEntityKey());
        assertEquals(sampleParameter.getName(), entry.getEntityLabel());
        assertEquals(3, entry.getOldValue());
        assertEquals(5, entry.getNewValue());
        assertEquals("tune", entry.getReason());
        assertEquals(actorId, entry.getActorId());
        assertEquals("ADMIN", entry.getActorRole());
        assertEquals(kind, entry.getActorKind());
        assertNull(entry.getActorName());
    }

    /** Verifies the name after organization metadata synchronization. */
    @Test
    @DisplayName("Organization definition names win over catalogue names after an update")
    void update_organizationDefinition_recordsUpdatedLabel() {
        // GIVEN
        OrganizationParameterDefinition definition = new OrganizationParameterDefinition();
        definition.setParamKey("PAR-13");
        definition.setStatus("ACTIVE");
        definition.setName("Previous name");
        definition.setValueType("INTEGER");
        when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, "PAR-13"))
                .thenReturn(Optional.of(definition));
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));

        // WHEN
        globalParameterService.update("PAR-13", UpdateParameterRequestDto.builder()
                .value(5).name("  Current name  ").build(), null, "admin-1");

        // THEN
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        assertEquals("Current name", record.getValue().getEntityLabel());
    }

    /** Verifies definition deletion uses null rather than the Kafka snapshot. */
    @Test
    @DisplayName("Deprecating an organization definition records the removed value and null")
    void deleteByKey_organizationDefinition_recordsDeprecation() {
        // GIVEN
        String key = "org.limit";
        OrganizationParameterDefinition definition = new OrganizationParameterDefinition();
        definition.setParamKey(key);
        definition.setStatus("ACTIVE");
        definition.setName("Course limit");
        definition.setValueType("INTEGER");
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID).paramKey(key).value(8).version(1).build();
        when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, key))
                .thenReturn(Optional.of(definition));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, key)).thenReturn(Optional.of(override));
        when(organizationParameterHistoryRepository.save(any(OrganizationParameterHistory.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        globalParameterService.deleteByKey(key, "admin-1");

        // THEN
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        AuditRecord entry = record.getValue();
        assertEquals(ORGANIZATION_ID, entry.getOrganizationId());
        assertEquals(AuditActions.PARAMETER_DELETED, entry.getEventType());
        assertEquals(AuditEntityTypes.PARAMETER_DEFINITION, entry.getEntityType());
        assertEquals(key, entry.getEntityKey());
        assertEquals("Course limit", entry.getEntityLabel());
        assertEquals(8, entry.getOldValue());
        assertNull(entry.getNewValue());
        assertEquals("ORGANIZATION_PARAMETER_DELETED", entry.getReason());
        assertEquals("admin-1", entry.getActorId());
        assertEquals("ADMIN", entry.getActorRole());
        assertEquals(AuditActorKind.PERSON, entry.getActorKind());
        assertNull(entry.getActorName());
    }

    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        sampleParameter = GlobalParameter.builder()
                .id(UUID.randomUUID())
                .paramKey("PAR-13")
                .name("Máximo de reintentos")
                .description("Límite de reintentos por desafío")
                .value(3)
                .version(1)
                .updatedBy("SYSTEM_SEED")
                .updatedAt(LocalDateTime.now().minusDays(1))
                .build();
        lenient().when(organizationParameterRepository.findAllByOrganizationId(ORGANIZATION_ID))
                .thenReturn(List.of());
        lenient().when(organizationParameterRepository.findByOrganizationIdAndParamKey(
                eq(ORGANIZATION_ID), anyString())).thenReturn(Optional.empty());
        lenient().when(organizationParameterRepository.findForUpdate(eq(ORGANIZATION_ID), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(globalParameterRepository.findDefinitionForUpdate(anyString()))
                .thenAnswer(invocation -> globalParameterRepository.findByParamKey(invocation.getArgument(0)));
        lenient().when(idempotencyKeyGuard.findCached(anyString(), eq(ORGANIZATION_ID)))
                .thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("findAll should return the mapped list of existing parameters")
    void findAll_withRecords_returnsMappedList() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(sampleParameter));

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("PAR-13", result.getFirst().getKey());
        assertEquals(3, result.getFirst().getValue());
        assertEquals(1, result.getFirst().getVersion());
        verify(globalParameterRepository).findAll();
    }

    @Test
    @DisplayName("findAll should leave out the parameters edited through the system settings")
    void findAll_withSystemSettingParameter_omitsItAndKeepsTheRest() {
        // GIVEN
        GlobalParameter institutionalDomains = GlobalParameter.builder()
                .id(UUID.randomUUID()).paramKey("PAR-26").name("Dominios").value(List.of("frc.utn.edu.ar"))
                .version(2).updatedBy("SYSTEM_SEED").updatedAt(LocalDateTime.now()).build();
        when(globalParameterRepository.findAll()).thenReturn(List.of(sampleParameter, institutionalDomains));

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        assertEquals(1, result.size());
        assertEquals("PAR-13", result.getFirst().getKey());
    }

    @Test
    @DisplayName("findEffectiveByKey resolves PAR-26 without an override as unrestricted")
    void findEffectiveByKey_par26WithoutOverride_returnsEmptyList() {
        // GIVEN
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-26").name("Institutional email domains").parameterType("SYSTEM")
                .valueType("ARRAY").defaultValue(List.of())
                .validationRules(Map.of("min_items", 0, "rule", "email_domains")).status("ACTIVE")
                .build();
        when(parameterDefinitionRepository.findById("PAR-26")).thenReturn(Optional.of(definition));

        // WHEN
        ParameterResponseDto result = globalParameterService.findEffectiveByKey("PAR-26");

        // THEN
        assertEquals(List.of(), result.getValue());
        assertEquals(0, result.getVersion());
        assertEquals(ORGANIZATION_ID, result.getOrganizationId());
        verify(globalParameterRepository).findByParamKey("PAR-26");
    }

    @Test
    @DisplayName("findAll should enrich every parameter from one read of definitions and capabilities")
    void findAll_withDeclaredDefinition_enrichesWithoutQueryingPerParameter() {
        // GIVEN
        GlobalParameter declared = GlobalParameter.builder()
                .id(UUID.randomUUID()).paramKey("t10.limit").name("Límite").value(10).version(1)
                .updatedBy("SYSTEM_SEED").updatedAt(LocalDateTime.now()).build();
        when(globalParameterRepository.findAll()).thenReturn(List.of(sampleParameter, declared));
        when(parameterDefinitionRepository.findAll()).thenReturn(List.of(ParameterDefinition.builder()
                .paramKey("t10.limit").ownerMicroservice("T10_ROADMAP").origin("DECLARED").parameterType("COURSE").build()));
        when(parameterCapabilityRepository.findAll()).thenReturn(List.of(ParameterCapability.builder()
                .ownerMicroservice("T10_ROADMAP").paramKey("t10.limit").readiness("READY").drift(true).build()));

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        ParameterResponseDto seeded = result.get(0);
        assertEquals(false, seeded.getDynamic());
        assertNull(seeded.getOrigin());
        ParameterResponseDto dynamic = result.get(1);
        assertEquals("T10_ROADMAP", dynamic.getOwnerMicroservice());
        assertEquals("DECLARED", dynamic.getOrigin());
        assertEquals("READY", dynamic.getReadiness());
        assertEquals(true, dynamic.getDrift());
        assertEquals(true, dynamic.getDynamic());
        assertEquals("COURSE", dynamic.getParameterType());
        verify(parameterDefinitionRepository, never()).findById(any());
        verify(parameterCapabilityRepository, never()).findByOwnerMicroserviceAndParamKey(any(), any());
    }

    @Test
    @DisplayName("findAll includes deprecated organization definitions with DEPRECATED status and active with CONFIRMED")
    void findAll_withOrganizationDefinitions_preservesDeprecatedAndConfirmedStatuses() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of());

        OrganizationParameterDefinition activeDef = new OrganizationParameterDefinition();
        activeDef.setId(UUID.randomUUID());
        activeDef.setOrganizationId(ORGANIZATION_ID);
        activeDef.setParamKey("org.active.param");
        activeDef.setName("Active Param");
        activeDef.setDescription("Active description");
        activeDef.setDefaultValue(10);
        activeDef.setValueType("INTEGER");
        activeDef.setParameterType("SYSTEM");
        activeDef.setStatus("ACTIVE");
        activeDef.setOrigin("MANUAL");
        activeDef.setCreatedAt(LocalDateTime.now().minusDays(2));
        activeDef.setCreatedBy("USER_1");

        OrganizationParameterDefinition deprecatedDef = new OrganizationParameterDefinition();
        deprecatedDef.setId(UUID.randomUUID());
        deprecatedDef.setOrganizationId(ORGANIZATION_ID);
        deprecatedDef.setParamKey("org.deprecated.param");
        deprecatedDef.setName("Deprecated Param");
        deprecatedDef.setDescription("Deprecated description");
        deprecatedDef.setDefaultValue(20);
        deprecatedDef.setValueType("INTEGER");
        deprecatedDef.setParameterType("SYSTEM");
        deprecatedDef.setStatus("DEPRECATED");
        deprecatedDef.setOrigin("MANUAL");
        deprecatedDef.setCreatedAt(LocalDateTime.now().minusDays(5));
        deprecatedDef.setCreatedBy("USER_1");

        when(organizationParameterDefinitionRepository.findAllByOrganizationIdOrderByParamKeyAsc(ORGANIZATION_ID))
                .thenReturn(List.of(activeDef, deprecatedDef));

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        assertNotNull(result);
        assertEquals(2, result.size());

        ParameterResponseDto activeResult = result.stream()
                .filter(p -> "org.active.param".equals(p.getKey()))
                .findFirst().orElseThrow();
        assertEquals("CONFIRMED", activeResult.getStatus());
        assertEquals(10, activeResult.getValue());

        ParameterResponseDto deprecatedResult = result.stream()
                .filter(p -> "org.deprecated.param".equals(p.getKey()))
                .findFirst().orElseThrow();
        assertEquals("DEPRECATED", deprecatedResult.getStatus());
        assertEquals(20, deprecatedResult.getValue());
    }

    @Test
    @DisplayName("findAll should return an empty list when there are no parameters")
    void findAll_withoutRecords_returnsEmptyList() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of());

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
        verify(globalParameterRepository).findAll();
    }

    private GlobalParameter catalogParameter(String key) {
        return GlobalParameter.builder()
                .id(UUID.randomUUID()).paramKey(key).name(key).value(1).version(1)
                .updatedBy("SYSTEM_SEED").updatedAt(LocalDateTime.now()).build();
    }

    private GlobalParameter catalogParameter(String key, String name, String type, String status) {
        GlobalParameter parameter = catalogParameter(key);
        parameter.setName(name);
        parameter.setParameterType(type);
        parameter.setStatus(status);
        return parameter;
    }

    private ParameterCatalogQueryDto catalogPage(int page, int size) {
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setPage(page);
        query.setSize(size);
        return query;
    }

    private List<String> keysOf(PageDto<ParameterResponseDto> page) {
        return page.getContent().stream().map(ParameterResponseDto::getKey).toList();
    }

    private void givenMixedCatalog() {
        GlobalParameter lives = catalogParameter("PAR-12", "Vidas iniciales", "COURSE", "CONFIRMED");
        lives.setDescription("Cantidad de vidas por desafio");
        when(globalParameterRepository.findAll()).thenReturn(List.of(
                lives,
                catalogParameter("PAR-01", "Tope de XP", "COURSE", "CONFIRMED"),
                catalogParameter("PAR-10", "Proveedor de IA", "SYSTEM", "CONFIRMED"),
                catalogParameter("PAR-05", "Ácido de prueba", "COURSE", "DEPRECATED"),
                catalogParameter("PAR-14", null, "SYSTEM", "DEPRECATED")));
    }

    @Test
    @DisplayName("findAll with type COURSE keeps only the course parameters and counts only them")
    void findAll_typeCourse_keepsOnlyCourseParametersAndCountsThem() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = catalogPage(0, 2);
        query.setType("course");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-01", "PAR-05"), keysOf(result));
        assertEquals(3, result.getTotalElements());
        assertEquals(2, result.getTotalPages());
    }

    @Test
    @DisplayName("findAll with status ACTIVE leaves the deprecated parameters out")
    void findAll_statusActive_leavesDeprecatedOut() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setStatus("ACTIVE");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-01", "PAR-10", "PAR-12"), keysOf(result));
    }

    @Test
    @DisplayName("findAll with status INACTIVE and type SYSTEM keeps only the deprecated system parameters")
    void findAll_statusInactiveAndTypeSystem_keepsOnlyDeprecatedSystemParameters() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setStatus("inactive");
        query.setType("SYSTEM");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-14"), keysOf(result));
        assertEquals(1, result.getTotalElements());
    }

    @Test
    @DisplayName("findAll with q matches the key, the name or the description, ignoring case")
    void findAll_searchTerm_matchesKeyNameOrDescriptionIgnoringCase() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto byDescription = new ParameterCatalogQueryDto();
        byDescription.setQ("  POR DESAFIO ");
        ParameterCatalogQueryDto byName = new ParameterCatalogQueryDto();
        byName.setQ("proveedor");
        ParameterCatalogQueryDto byKey = new ParameterCatalogQueryDto();
        byKey.setQ("par-0");

        // WHEN
        PageDto<ParameterResponseDto> descriptionResult = globalParameterService.findAll(byDescription);
        PageDto<ParameterResponseDto> nameResult = globalParameterService.findAll(byName);
        PageDto<ParameterResponseDto> keyResult = globalParameterService.findAll(byKey);

        // THEN
        assertEquals(List.of("PAR-12"), keysOf(descriptionResult));
        assertEquals(List.of("PAR-10"), keysOf(nameResult));
        assertEquals(List.of("PAR-01", "PAR-05"), keysOf(keyResult));
    }

    @Test
    @DisplayName("findAll with a q nothing matches returns an empty page with zero totals")
    void findAll_searchWithoutMatches_returnsEmptyPageWithZeroTotals() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setQ("inexistente");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(0, result.getTotalElements());
        assertEquals(0, result.getTotalPages());
    }

    @Test
    @DisplayName("findAll with blank filters applies none and keeps the order by key")
    void findAll_blankFilters_applyNoneAndKeepKeyOrder() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setType(" ");
        query.setStatus("");
        query.setQ("   ");
        query.setSort(" ");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-01", "PAR-05", "PAR-10", "PAR-12", "PAR-14"), keysOf(result));
    }

    @Test
    @DisplayName("findAll sorted by name orders by the name shown ignoring accents, the key when there is no name")
    void findAll_sortByName_ordersByShownNameIgnoringAccents() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setSort("NAME");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        // "Ácido" sorts with the a's, and PAR-14 (no name) sorts by its key.
        assertEquals(List.of("PAR-05", "PAR-14", "PAR-10", "PAR-01", "PAR-12"), keysOf(result));
    }

    @Test
    @DisplayName("findAll sorted by name descending reverses the order of the names")
    void findAll_sortByNameDescending_reversesTheOrder() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setSort("name,desc");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-12", "PAR-01", "PAR-10", "PAR-14", "PAR-05"), keysOf(result));
    }

    @Test
    @DisplayName("findAll sorted by key descending reverses the order of the keys")
    void findAll_sortByKeyDescending_reversesTheKeys() {
        // GIVEN
        givenMixedCatalog();
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setSort("key,desc");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-14", "PAR-12", "PAR-10", "PAR-05", "PAR-01"), keysOf(result));
    }

    @Test
    @DisplayName("findAll sorted by name breaks ties between equal names by key, whatever the direction")
    void findAll_sortByNameWithEqualNames_breaksTiesByKey() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(
                catalogParameter("PAR-09", "Igual", "COURSE", "CONFIRMED"),
                catalogParameter("PAR-02", "igual", "COURSE", "CONFIRMED")));
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        query.setSort("name,desc");

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(query);

        // THEN
        assertEquals(List.of("PAR-02", "PAR-09"), keysOf(result));
    }

    @Test
    @DisplayName("findAll with defaults returns the whole catalog in one page of 100 sorted by key")
    void findAll_defaultQuery_returnsWholeCatalogSortedByKey() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(
                catalogParameter("PAR-03"), catalogParameter("PAR-01"), catalogParameter("PAR-02")));

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto());

        // THEN
        assertEquals(List.of("PAR-01", "PAR-02", "PAR-03"),
                result.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(0, result.getPage());
        assertEquals(100, result.getSize());
        assertEquals(3, result.getTotalElements());
        assertEquals(1, result.getTotalPages());
    }

    @Test
    @DisplayName("findAll with size 2 returns consecutive slices of the key-sorted catalog")
    void findAll_sizeTwo_returnsConsecutiveSlices() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(
                catalogParameter("PAR-05"), catalogParameter("PAR-02"), catalogParameter("PAR-04"),
                catalogParameter("PAR-01"), catalogParameter("PAR-03")));

        // WHEN
        PageDto<ParameterResponseDto> first = globalParameterService.findAll(catalogPage(0, 2));
        PageDto<ParameterResponseDto> second = globalParameterService.findAll(catalogPage(1, 2));
        PageDto<ParameterResponseDto> third = globalParameterService.findAll(catalogPage(2, 2));

        // THEN
        assertEquals(List.of("PAR-01", "PAR-02"),
                first.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(List.of("PAR-03", "PAR-04"),
                second.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(List.of("PAR-05"),
                third.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(5, first.getTotalElements());
        assertEquals(3, first.getTotalPages());
        assertEquals(5, third.getTotalElements());
    }

    @Test
    @DisplayName("findAll leaves PAR-26 out of both the page content and total_elements")
    void findAll_par26InDatabase_isExcludedFromContentAndTotals() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(
                catalogParameter("PAR-01"), catalogParameter("PAR-26"), catalogParameter("PAR-02")));

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto());

        // THEN
        assertEquals(List.of("PAR-01", "PAR-02"),
                result.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(2, result.getTotalElements());
    }

    @Test
    @DisplayName("findAll past the last page returns empty content with the real totals")
    void findAll_pagePastEnd_returnsEmptyContentWithRealTotals() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(
                catalogParameter("PAR-01"), catalogParameter("PAR-02"), catalogParameter("PAR-03")));

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(catalogPage(5, 2));

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(5, result.getPage());
        assertEquals(3, result.getTotalElements());
        assertEquals(2, result.getTotalPages());
    }

    @Test
    @DisplayName("findAll merges organization-owned definitions into the sorted page and totals")
    void findAll_organizationOwnedDefinition_isMergedSortedAndCounted() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of(catalogParameter("PAR-13")));
        OrganizationParameterDefinition owned = new OrganizationParameterDefinition();
        owned.setId(UUID.randomUUID());
        owned.setOrganizationId(ORGANIZATION_ID);
        owned.setParamKey("org.owned.param");
        owned.setName("Owned");
        owned.setDefaultValue(7);
        owned.setValueType("INTEGER");
        owned.setParameterType("SYSTEM");
        owned.setStatus("ACTIVE");
        owned.setOrigin("MANUAL");
        owned.setCreatedAt(LocalDateTime.now());
        owned.setCreatedBy("USER_1");
        when(organizationParameterDefinitionRepository.findAllByOrganizationIdOrderByParamKeyAsc(ORGANIZATION_ID))
                .thenReturn(List.of(owned));

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto());

        // THEN
        assertEquals(List.of("PAR-13", "org.owned.param"),
                result.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(2, result.getTotalElements());
    }

    @Test
    @DisplayName("findAll with an empty catalog returns an empty envelope with zero totals")
    void findAll_emptyCatalog_returnsEmptyEnvelope() {
        // GIVEN
        when(globalParameterRepository.findAll()).thenReturn(List.of());

        // WHEN
        PageDto<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto());

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(100, result.getSize());
        assertEquals(0, result.getTotalElements());
        assertEquals(0, result.getTotalPages());
    }

    @Test
    @DisplayName("findByKey should return the corresponding DTO when the parameter exists")
    void findByKey_existingKey_returnsDto() {
        // GIVEN
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));

        // WHEN
        ParameterResponseDto result = globalParameterService.findByKey("PAR-13");

        // THEN
        assertNotNull(result);
        assertEquals("PAR-13", result.getKey());
        assertEquals(3, result.getValue());
        assertEquals(1, result.getVersion());
        verify(globalParameterRepository).findByParamKey("PAR-13");
    }

    @Test
    @DisplayName("findAll reads the global catalogue for a service without organization")
    void findAll_serviceWithoutOrganization_returnsGlobalCatalogue() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "service");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(globalParameterRepository.findAll()).thenReturn(List.of(sampleParameter));

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        assertEquals(1, result.size());
        assertEquals(3, result.getFirst().getValue());
        verify(organizationParameterRepository, never()).findAllByOrganizationId(any());
    }

    @Test
    @DisplayName("findByKey reads the global value for a service without organization")
    void findByKey_serviceWithoutOrganization_returnsGlobalValue() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "service");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));

        // WHEN
        ParameterResponseDto result = globalParameterService.findByKey("PAR-13");

        // THEN
        assertEquals(3, result.getValue());
        verify(organizationParameterRepository, never()).findByOrganizationIdAndParamKey(any(), anyString());
    }

    @Test
    @DisplayName("findByKey gives a scheduled job outside any request the global value")
    void findByKey_nonRequestThread_returnsGlobalValue() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));

        // WHEN
        ParameterResponseDto result = globalParameterService.findByKey("PAR-13");

        // THEN
        assertEquals(3, result.getValue());
        verify(organizationParameterRepository, never()).findByOrganizationIdAndParamKey(any(), anyString());
    }

    @Test
    @DisplayName("findByKeyForOrganization reads the override of the organization with no request at all")
    void findByKeyForOrganization_nonRequestThread_returnsTheOrganizationOverride() {
        // GIVEN: an asynchronous job thread, which has no request and so no organization header
        RequestContextHolder.resetRequestAttributes();
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID)
                .paramKey("PAR-13")
                .value(9)
                .version(4)
                .updatedAt(LocalDateTime.now())
                .build();
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, "PAR-13"))
                .thenReturn(Optional.of(override));

        // WHEN
        ParameterResponseDto result = globalParameterService.findByKeyForOrganization("PAR-13", ORGANIZATION_ID);

        // THEN: findByKey would have read the platform default here
        assertEquals(9, result.getValue());
        assertEquals(4, result.getVersion());
        assertEquals(ORGANIZATION_ID, result.getOrganizationId());
    }

    @Test
    @DisplayName("findByKeyForOrganization without an organization reads the platform default")
    void findByKeyForOrganization_nullOrganization_returnsTheGlobalValue() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));

        // WHEN
        ParameterResponseDto result = globalParameterService.findByKeyForOrganization("PAR-13", null);

        // THEN
        assertEquals(3, result.getValue());
        verify(organizationParameterRepository, never()).findByOrganizationIdAndParamKey(any(), anyString());
    }

    @Test
    @DisplayName("findAll without organization context returns platform defaults")
    void findAll_withoutOrganization_returnsGlobalCatalog() {
        // GIVEN
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        when(globalParameterRepository.findAll()).thenReturn(List.of(sampleParameter));

        // WHEN
        List<ParameterResponseDto> result = globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent();

        // THEN
        assertEquals(1, result.size());
        assertEquals("PAR-13", result.getFirst().getKey());
        verify(organizationParameterRepository, never()).findAllByOrganizationId(any());
    }

    @Test
    @DisplayName("findByKey uses this organization's override")
    void findByKey_organizationOverride_returnsScopedValue() {
        // GIVEN
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID)
                .paramKey("PAR-13")
                .value(9)
                .version(4)
                .updatedAt(LocalDateTime.now())
                .build();
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, "PAR-13"))
                .thenReturn(Optional.of(override));

        // WHEN
        ParameterResponseDto result = globalParameterService.findByKey("PAR-13");

        // THEN
        assertEquals(9, result.getValue());
        assertEquals(4, result.getVersion());
        verify(organizationParameterRepository)
                .findByOrganizationIdAndParamKey(ORGANIZATION_ID, "PAR-13");
    }

    @Test
    @DisplayName("findByKey should throw ParameterNotFoundException when the parameter does not exist")
    void findByKey_nonExistingKey_throwsParameterNotFoundException() {
        // GIVEN
        when(globalParameterRepository.findByParamKey("PAR-99")).thenReturn(Optional.empty());

        // WHEN & THEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> globalParameterService.findByKey("PAR-99"));
        assertEquals("Parameter not found with key: PAR-99", ex.getMessage());
        verify(globalParameterRepository).findByParamKey("PAR-99");
    }

    @Test
    @DisplayName("update should persist entity, save history record with reason and emit outbox/audit")
    void update_validValue_persistsAndSavesHistoryAndEmitsEvents() {
        // GIVEN
        String key = "PAR-13";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(5)
                .reason("Ajuste acordado en reunión pedagógica")
                .build();
        String actorId = "USR-ADMIN-10";
        String idempotencyKey = "uuid-idem-001";

        when(idempotencyKeyGuard.findCached(idempotencyKey, ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ParameterResponseDto result = globalParameterService.update(key, request, idempotencyKey, actorId);

        // THEN
        assertNotNull(result);
        assertEquals("PAR-13", result.getKey());
        assertEquals(5, result.getValue());
        assertEquals(2, result.getVersion());
        assertEquals("SYSTEM_SEED", sampleParameter.getUpdatedBy());

        // Verificar guardado y flush de entidad
        ArgumentCaptor<OrganizationParameter> overrideCaptor = ArgumentCaptor.forClass(OrganizationParameter.class);
        verify(organizationParameterRepository).saveAndFlush(overrideCaptor.capture());
        assertEquals(ORGANIZATION_ID, overrideCaptor.getValue().getOrganizationId());
        assertEquals(actorId, overrideCaptor.getValue().getUpdatedBy());

        // Verificar guardado de historial inmutable con el motivo y la nueva versión (CA1)
        ArgumentCaptor<OrganizationParameterHistory> historyCaptor = ArgumentCaptor.forClass(OrganizationParameterHistory.class);
        verify(organizationParameterHistoryRepository).save(historyCaptor.capture());
        OrganizationParameterHistory savedHistory = historyCaptor.getValue();
        assertEquals("PAR-13", savedHistory.getParamKey());
        assertEquals(5, savedHistory.getValue());
        assertEquals(2, savedHistory.getVersion());
        assertEquals("Ajuste acordado en reunión pedagógica", savedHistory.getReason());
        assertEquals(actorId, savedHistory.getUpdatedBy());

        // Verificar outbox y auditoria
        verify(parameterChangeRecorder).record(any(GlobalParameter.class), eq(3), eq(ORGANIZATION_ID));
        ArgumentCaptor<AdministrativeAuditEventDto> auditCaptor =
                ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(administrativeAuditPublisher).publish(auditCaptor.capture(), eq(ORGANIZATION_ID));
        AdministrativeAuditEventDto capturedAudit = auditCaptor.getValue();
        assertEquals("PARAMETER_CHANGED", capturedAudit.getAction());
        assertEquals("OrganizationParameter", capturedAudit.getTarget());
        assertEquals("PAR-13", capturedAudit.getTargetKey());
        assertEquals(actorId, capturedAudit.getActorId());
        assertEquals("ADMIN", capturedAudit.getActorRole());
        assertEquals(Map.of("value", 3), capturedAudit.getOldValue());
        assertEquals(Map.of("value", 5), capturedAudit.getNewValue());
        verify(idempotencyKeyGuard).remember(idempotencyKey, key, result, ORGANIZATION_ID);
    }

    @Test
    @DisplayName("update stores an empty history reason when the admin omits the reason")
    void update_nullReason_savesEmptyStringInHistory() {
        // GIVEN an update without a reason (the reason is optional)
        String key = "PAR-13";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).build();
        when(idempotencyKeyGuard.findCached("uuid-idem-noreason", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        globalParameterService.update(key, request, "uuid-idem-noreason", "USR-ADMIN-10");

        // THEN the history row keeps an empty string, never null (the column is NOT NULL, V7)
        ArgumentCaptor<OrganizationParameterHistory> historyCaptor = ArgumentCaptor.forClass(OrganizationParameterHistory.class);
        verify(organizationParameterHistoryRepository).save(historyCaptor.capture());
        assertEquals("", historyCaptor.getValue().getReason());
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        assertNull(record.getValue().getReason());
    }

    @Test
    @DisplayName("update trims a blank reason to an empty string before saving history")
    void update_blankReason_trimsAndStoresEmptyString() {
        // GIVEN an update whose reason is only whitespace
        when(idempotencyKeyGuard.findCached("uuid-idem-blank", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        globalParameterService.update("PAR-13",
                UpdateParameterRequestDto.builder().value(5).reason("   ").build(),
                "uuid-idem-blank", "USR-ADMIN-10");

        // THEN
        ArgumentCaptor<OrganizationParameterHistory> historyCaptor = ArgumentCaptor.forClass(OrganizationParameterHistory.class);
        verify(organizationParameterHistoryRepository).save(historyCaptor.capture());
        assertEquals("", historyCaptor.getValue().getReason());
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        assertNull(record.getValue().getReason());
    }

    @Test
    @DisplayName("update trims a real reason and keeps its content when it only carries padding spaces")
    void update_paddedReason_trimsAndKeepsContent() {
        // GIVEN an update whose reason has surrounding spaces, which are padding only
        when(idempotencyKeyGuard.findCached("uuid-idem-padded", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        globalParameterService.update("PAR-13",
                UpdateParameterRequestDto.builder().value(5).reason("  Curva ajustada por feedback  ").build(),
                "uuid-idem-padded", "USR-ADMIN-10");

        // THEN the history keeps the trimmed content, without leading or trailing spaces
        ArgumentCaptor<OrganizationParameterHistory> historyCaptor = ArgumentCaptor.forClass(OrganizationParameterHistory.class);
        verify(organizationParameterHistoryRepository).save(historyCaptor.capture());
        assertEquals("Curva ajustada por feedback", historyCaptor.getValue().getReason());
    }

    @Test
    @DisplayName("update writes the change instant in UTC even when the JVM runs in another zone")
    void update_jvmInAnotherZone_writesUpdatedAtInUtc() {
        // GIVEN a JVM three hours behind UTC, like a developer machine in Argentina
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Argentina/Buenos_Aires"));
        try {
            when(idempotencyKeyGuard.findCached("uuid-idem-utc", ORGANIZATION_ID)).thenReturn(Optional.empty());
            when(globalParameterRepository.findByParamKey("PAR-13")).thenReturn(Optional.of(sampleParameter));
            when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC);

            // WHEN
            globalParameterService.update("PAR-13",
                    UpdateParameterRequestDto.builder().value(5).reason("UTC check").build(),
                    "uuid-idem-utc", "USR-ADMIN-10");

            // THEN
            LocalDateTime after = LocalDateTime.now(ZoneOffset.UTC);
            ArgumentCaptor<OrganizationParameterHistory> historyCaptor = ArgumentCaptor.forClass(OrganizationParameterHistory.class);
            verify(organizationParameterHistoryRepository).save(historyCaptor.capture());
            LocalDateTime written = historyCaptor.getValue().getUpdatedAt();
            assertTrue(!written.isBefore(before) && !written.isAfter(after),
                    "updated_at " + written + " is not between " + before + " and " + after + " (UTC)");
            ArgumentCaptor<OrganizationParameter> overrideCaptor = ArgumentCaptor.forClass(OrganizationParameter.class);
            verify(organizationParameterRepository).saveAndFlush(overrideCaptor.capture());
            assertEquals(written, overrideCaptor.getValue().getUpdatedAt());
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    @DisplayName("update without an idempotency key saves and emits events without touching the cache")
    void update_nullIdempotencyKey_savesWithoutCache() {
        // GIVEN an internal caller (system settings) that has no Idempotency-Key header
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Internal").build();
        when(globalParameterRepository.findDefinitionForUpdate("PAR-13"))
                .thenReturn(Optional.of(sampleParameter));

        // WHEN
        ParameterResponseDto result = globalParameterService.update("PAR-13", request, null, "admin-1");

        // THEN
        assertEquals(5, result.getValue());
        assertEquals(2, result.getVersion());
        verify(organizationParameterHistoryRepository).save(any(OrganizationParameterHistory.class));
        verify(parameterChangeRecorder).record(any(GlobalParameter.class), eq(3), eq(ORGANIZATION_ID));
        verify(globalParameterRepository, never()).save(any());
        verifyNoInteractions(idempotencyKeyGuard);
    }

    @Test
    @DisplayName("update should return cached response when idempotency key is already cached")
    void update_cachedIdempotencyKey_returnsCachedResponseWithoutModifying() {
        // GIVEN
        String idempotencyKey = "cached-key-123";
        ParameterResponseDto cachedResponse = ParameterResponseDto.builder()
                .key("PAR-13")
                .value(3)
                .version(1)
                .build();

        when(idempotencyKeyGuard.findCached(idempotencyKey, ORGANIZATION_ID)).thenReturn(Optional.of(cachedResponse));

        // WHEN
        ParameterResponseDto result = globalParameterService.update(
                "PAR-13",
                UpdateParameterRequestDto.builder().value(5).reason("Ajuste idempotente").build(),
                idempotencyKey,
                "admin-1");

        // THEN
        assertNotNull(result);
        assertEquals(cachedResponse, result);
        verify(globalParameterRepository, never()).findByParamKey(any());
        verify(globalParameterRepository, never()).save(any());
        verify(organizationParameterHistoryRepository, never()).save(any());
        verify(administrativeAuditPublisher, never()).publish(any(), any());
    }

    @Test
    @DisplayName("update should throw ParameterNotFoundException when key does not exist")
    void update_nonExistingKey_throwsParameterNotFoundException() {
        // GIVEN
        String key = "PAR-99";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(10)
                .reason("Inexistente")
                .build();

        when(idempotencyKeyGuard.findCached("idem-1", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.empty());

        // WHEN & THEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> globalParameterService.update(key, request, "idem-1", "admin"));
        assertEquals("Parameter not found with key: " + key, ex.getMessage());
    }

    @Test
    @DisplayName("update rejects an organization override of a platform-owned definition")
    void update_platformScopedDefinition_isForbiddenAndStoresNothing() {
        // GIVEN
        String key = "PAR-24";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(30)
                .reason("Not allowed")
                .build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key).name("Session timeout").parameterType("SYSTEM")
                .valueType("INTEGER").defaultValue(15).status("ACTIVE").scope("PLATFORM")
                .build();
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(sampleParameter));
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(definition));

        // WHEN
        BackofficeException ex = assertThrows(BackofficeException.class,
                () -> globalParameterService.update(key, request, null, "admin"));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN, ex.getErrorCode().getHttpStatus());
        verify(organizationParameterRepository, never()).saveAndFlush(any(OrganizationParameter.class));
        verify(organizationParameterHistoryRepository, never()).save(any(OrganizationParameterHistory.class));
    }

    @Test
    @DisplayName("update should validate the normalized value through the validation service")
    void update_wholeDecimals_validatesTheNormalizedValue() {
        // GIVEN: PAR-01 sent with whole decimals (100.0), which are written as integers first
        String key = "PAR-01";
        GlobalParameter param01 = GlobalParameter.builder()
                .paramKey(key)
                .value(Map.of("easy", 100, "medium", 250, "hard", 500))
                .version(1)
                .build();
        Map<String, Double> sent = new LinkedHashMap<>();
        sent.put("easy", 100.0);
        sent.put("medium", 250.0);
        sent.put("hard", 500.0);
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(sent).reason("Decimals").build();

        when(idempotencyKeyGuard.findCached("k", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param01));
        when(organizationParameterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        globalParameterService.update(key, request, "k", "admin");

        // THEN
        verify(parameterValidationService).validateOrThrow(key, Map.of("easy", 100L, "medium", 250L, "hard", 500L));
    }

    @Test
    @DisplayName("update should propagate a rejected value and save nothing")
    void update_validationRejectsValue_propagatesAndSavesNothing() {
        // GIVEN
        String key = "PAR-13";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Adjustment").build();
        givenExistingParameter(key, sampleParameter);
        doThrow(new InvalidParameterValueException("Value out of range"))
                .when(parameterValidationService).validateOrThrow(eq(key), any());

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> globalParameterService.update(key, request, "idem", "admin"));

        // THEN
        assertEquals("Value out of range", ex.getMessage());
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("update should propagate a broken business rule as 422 and save nothing")
    void update_businessRuleViolation_propagatesAndSavesNothing() {
        // GIVEN
        String key = "PAR-13";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Adjustment").build();
        givenExistingParameter(key, sampleParameter);
        doThrow(new BusinessRuleViolationException("XP values must increase"))
                .when(parameterValidationService).validateOrThrow(eq(key), any());

        // WHEN
        BusinessRuleViolationException ex = assertThrows(
                BusinessRuleViolationException.class,
                () -> globalParameterService.update(key, request, "idem", "admin"));

        // THEN
        assertEquals("XP values must increase", ex.getReason());
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("update should throw ParameterNotFoundException when the key has no definition and save nothing")
    void update_keyWithoutDefinition_throwsParameterNotFoundAndSavesNothing() {
        // GIVEN: the global parameter exists but no definition describes it
        String key = "PAR-13";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Adjustment").build();
        givenExistingParameter(key, sampleParameter);
        doThrow(new ParameterNotFoundException(key))
                .when(parameterValidationService).validateOrThrow(eq(key), any());

        // WHEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> globalParameterService.update(key, request, "idem", "admin"));

        // THEN
        assertEquals("Parameter not found with key: " + key, ex.getMessage());
        verifyNothingWasWritten();
    }

    @Test
    @DisplayName("update should not validate when the global parameter does not exist")
    void update_nonExistingGlobalParameter_doesNotValidate() {
        // GIVEN
        String key = "PAR-99";
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(10).reason("Inexistente").build();
        when(idempotencyKeyGuard.findCached("idem", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.empty());

        // WHEN
        assertThrows(ParameterNotFoundException.class,
                () -> globalParameterService.update(key, request, "idem", "admin"));

        // THEN
        verifyNoInteractions(parameterValidationService);
    }

    @Test
    @DisplayName("update should not validate when the idempotency key is already cached")
    void update_cachedIdempotencyKey_doesNotValidate() {
        // GIVEN
        ParameterResponseDto cached = ParameterResponseDto.builder().key("PAR-13").value(3).version(1).build();
        when(idempotencyKeyGuard.findCached("cached", ORGANIZATION_ID)).thenReturn(Optional.of(cached));
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(5).reason("Adjustment").build();

        // WHEN
        globalParameterService.update("PAR-13", request, "cached", "admin");

        // THEN
        verifyNoInteractions(parameterValidationService);
    }

    private void givenExistingParameter(String key, GlobalParameter parameter) {
        when(idempotencyKeyGuard.findCached("idem", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(parameter));
        // Only used when the value is accepted; a rejected value must never get here
        lenient().when(organizationParameterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private void verifyNothingWasWritten() {
        verify(globalParameterRepository, never()).saveAndFlush(any());
        verify(organizationParameterHistoryRepository, never()).save(any());
        verify(idempotencyKeyGuard, never()).remember(any(), any(), any(), any());
        verifyNoInteractions(parameterChangeRecorder, administrativeAuditPublisher);
    }

    @Test
    @DisplayName("update should support list/array structure for level curve (PAR-09)")
    void update_levelCurveAsArray_updatesSuccessfully() {
        // GIVEN
        String key = "PAR-09";
        GlobalParameter param09 = GlobalParameter.builder()
                .paramKey(key)
                .value(List.of(Map.of("nivel", 1, "xpRequerida", 0)))
                .version(1)
                .build();

        when(idempotencyKeyGuard.findCached("k", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param09));
        when(organizationParameterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        List<Map<String, Object>> newLevels = new ArrayList<>();
        for (int level = 1; level <= 10; level++) {
            newLevels.add(Map.of("nivel", level, "xpRequerida", (level - 1) * 500));
        }
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(newLevels).reason("Curva actualizada").build();
        ParameterResponseDto response = globalParameterService.update(key, request, "k", "admin");

        // THEN
        assertNotNull(response);
        assertEquals(newLevels, response.getValue());
    }

    @Test
    @DisplayName("update should save whole decimals as integers (PAR-01)")
    void update_wholeDecimals_savesIntegers() {
        // GIVEN
        String key = "PAR-01";
        GlobalParameter param01 = GlobalParameter.builder()
                .paramKey(key)
                .value(Map.of("easy", 100, "medium", 250, "hard", 500))
                .version(1)
                .build();

        when(idempotencyKeyGuard.findCached("k", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param01));
        when(organizationParameterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        Map<String, Double> sent = new LinkedHashMap<>();
        sent.put("easy", 100.0);
        sent.put("medium", 250.0);
        sent.put("hard", 500.0);
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder().value(sent).reason("Decimales").build();
        ParameterResponseDto response = globalParameterService.update(key, request, "k", "admin");

        // THEN
        assertEquals(Map.of("easy", 100L, "medium", 250L, "hard", 500L), response.getValue());
    }

    @Test
    @DisplayName("findHistoryByKey should return ordered history with previousValue populated")
    void findHistoryByKey_existingKey_returnsOrderedHistoryWithPreviousValues() {
        // GIVEN
        String key = "PAR-13";
        OrganizationParameterHistory v1 = OrganizationParameterHistory.builder()
                .organizationId(ORGANIZATION_ID)
                .paramKey(key)
                .value(4)
                .version(2)
                .reason("First organization override")
                .updatedBy("admin-001")
                .updatedAt(LocalDateTime.now().minusDays(2))
                .build();
        OrganizationParameterHistory v2 = OrganizationParameterHistory.builder()
                .organizationId(ORGANIZATION_ID)
                .paramKey(key)
                .value(5)
                .version(3)
                .reason("Adjusted after teacher feedback")
                .updatedBy("admin-001")
                .updatedAt(LocalDateTime.now().minusDays(1))
                .build();

        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v2, v1), PageRequest.of(0, 10), 2));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 2))
                .thenReturn(Optional.empty());

        // WHEN
        PageDto<ParameterHistoryResponseDto> page =
                globalParameterService.findHistoryByKey(key, new PageQueryDto());
        List<ParameterHistoryResponseDto> history = page.getContent();

        // THEN
        assertNotNull(history);
        assertEquals(2, history.size());
        // Descending order (v2 first, then v1)
        assertEquals(3, history.get(0).getVersion());
        assertEquals(5, history.get(0).getValue());
        assertEquals(4, history.get(0).getPreviousValue());
        assertEquals("Adjusted after teacher feedback", history.get(0).getReason());

        assertEquals(2, history.get(1).getVersion());
        assertEquals(4, history.get(1).getValue());
        assertEquals(3, history.get(1).getPreviousValue());
        assertEquals(0, page.getPage());
        assertEquals(10, page.getSize());
        assertEquals(2, page.getTotalElements());
        assertEquals(1, page.getTotalPages());
    }

    @Test
    @DisplayName("findHistoryByKey should throw ParameterNotFoundException when key does not exist")
    void findHistoryByKey_nonExistingKey_throwsParameterNotFoundException() {
        // GIVEN
        when(globalParameterRepository.existsByParamKey("PAR-99")).thenReturn(false);

        // WHEN & THEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> globalParameterService.findHistoryByKey("PAR-99", new PageQueryDto()));
        assertEquals("Parameter not found with key: PAR-99", ex.getMessage());
        verifyNoInteractions(organizationParameterHistoryRepository, globalParameterHistoryRepository);
    }

    @Test
    @DisplayName("findHistoryByKey for an organization takes the oldest row's previous value from the predecessor lookup")
    void findHistoryByKey_organizationPageBoundary_usesPredecessorLookup() {
        // GIVEN
        String key = "PAR-13";
        OrganizationParameterHistory v3 = organizationRow(key, 3, 30);
        OrganizationParameterHistory v2 = organizationRow(key, 2, 20);
        OrganizationParameterHistory v1 = organizationRow(key, 1, 10);
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v3, v2), PageRequest.of(0, 2), 3));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 2))
                .thenReturn(Optional.of(v1));

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(
                key, PageQueryDto.builder().page(0).size(2).build());

        // THEN
        assertEquals(2, page.getContent().size());
        assertEquals(20, page.getContent().get(0).getPreviousValue());
        assertEquals(10, page.getContent().get(1).getPreviousValue());
        assertEquals(3, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        verify(organizationParameterHistoryRepository)
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 2);
    }

    @Test
    @DisplayName("findHistoryByKey for an organization falls back to the global value when there is no predecessor")
    void findHistoryByKey_organizationFirstVersion_fallsBackToGlobalValue() {
        // GIVEN
        String key = "PAR-13";
        OrganizationParameterHistory v1 = organizationRow(key, 1, 10);
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v1), PageRequest.of(0, 10), 1));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(key, new PageQueryDto());

        // THEN
        assertEquals(3, page.getContent().getFirst().getPreviousValue());
    }

    @Test
    @DisplayName("findHistoryByKey without paging gives the oldest organization row the global value as previous")
    void findHistoryByKeyArray_organizationContext_oldestFallsBackToGlobalValue() {
        // GIVEN
        String key = "PAR-13";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(sampleParameter));
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), argThat(Pageable::isUnpaged)))
                .thenReturn(new PageImpl<>(List.of(organizationRow(key, 2, 20), organizationRow(key, 1, 10))));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        List<ParameterHistoryResponseDto> history = globalParameterService.findHistoryByKey(key);

        // THEN
        assertEquals(2, history.size());
        assertEquals(10, history.get(0).getPreviousValue());
        assertEquals(3, history.get(1).getPreviousValue());
        verifyNoInteractions(globalParameterHistoryRepository);
    }

    @Test
    @DisplayName("findHistoryByKey for an organization falls back to the owned definition default without a global value")
    void findHistoryByKey_organizationOwnedDefinition_fallsBackToDefaultValue() {
        // GIVEN
        String key = "org.owned";
        OrganizationParameterHistory v1 = organizationRow(key, 1, "x");
        OrganizationParameterDefinition definition = new OrganizationParameterDefinition();
        definition.setDefaultValue("base");
        when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, key))
                .thenReturn(Optional.of(definition));
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(false);
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.empty());
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v1), PageRequest.of(0, 10), 1));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(key, new PageQueryDto());

        // THEN
        assertEquals("base", page.getContent().getFirst().getPreviousValue());
    }

    @Test
    @DisplayName("findHistoryByKey for an organization falls back to an empty list when no global value nor default exists")
    void findHistoryByKey_organizationPar26WithoutBaseline_fallsBackToEmptyList() {
        // GIVEN
        String key = "PAR-26";
        OrganizationParameterHistory v1 = organizationRow(key, 1, List.of("a.edu"));
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(false);
        when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, key))
                .thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.empty());
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v1), PageRequest.of(0, 10), 1));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(ORGANIZATION_ID, key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(key, new PageQueryDto());

        // THEN
        assertEquals(List.of(), page.getContent().getFirst().getPreviousValue());
    }

    @Test
    @DisplayName("findHistoryByKey for an organization with an empty page skips the predecessor lookup and keeps totals")
    void findHistoryByKey_organizationPagePastEnd_returnsEmptyContentWithTotals() {
        // GIVEN
        String key = "PAR-13";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(5, 10), 3));

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(
                key, PageQueryDto.builder().page(5).build());

        // THEN
        assertTrue(page.getContent().isEmpty());
        assertEquals(5, page.getPage());
        assertEquals(3, page.getTotalElements());
        assertEquals(1, page.getTotalPages());
        verify(organizationParameterHistoryRepository, never())
                .findTopByOrganizationIdAndParamKeyAndVersionLessThanOrderByVersionDesc(any(), anyString(), any());
    }

    @Test
    @DisplayName("findHistoryByKey for an organization never reads another organization's rows")
    void findHistoryByKey_organizationContext_queriesOnlyItsOwnOrganization() {
        // GIVEN
        String key = "PAR-13";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        // WHEN
        globalParameterService.findHistoryByKey(key, new PageQueryDto());

        // THEN
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(organizationParameterHistoryRepository).findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), pageable.capture());
        assertEquals(0, pageable.getValue().getPageNumber());
        assertEquals(10, pageable.getValue().getPageSize());
        verifyNoInteractions(globalParameterHistoryRepository);
    }

    @Test
    @DisplayName("findHistoryByKey for an organization throws not found when neither global nor owned definition exists")
    void findHistoryByKey_organizationUnknownKey_throwsParameterNotFoundException() {
        // GIVEN
        when(globalParameterRepository.existsByParamKey("PAR-99")).thenReturn(false);
        when(organizationParameterDefinitionRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, "PAR-99"))
                .thenReturn(Optional.empty());

        // WHEN & THEN
        assertThrows(ParameterNotFoundException.class,
                () -> globalParameterService.findHistoryByKey("PAR-99", new PageQueryDto()));
        verifyNoInteractions(organizationParameterHistoryRepository);
    }

    private OrganizationParameterHistory organizationRow(String key, int version, Object value) {
        return OrganizationParameterHistory.builder()
                .organizationId(ORGANIZATION_ID)
                .paramKey(key)
                .value(value)
                .version(version)
                .reason("reason " + version)
                .updatedBy("admin-001")
                .updatedAt(LocalDateTime.now())
                .build();
    }

    private GlobalParameterHistory globalRow(String key, int version, Object value) {
        return GlobalParameterHistory.builder()
                .paramKey(key)
                .version(version)
                .value(value)
                .reason("reason " + version)
                .updatedBy("admin")
                .updatedAt(LocalDateTime.now())
                .build();
    }

    @Test
    @DisplayName("update should successfully validate and update candidate parameters PAR-15, 19, 20, 22, 23")
    void update_candidateParameters_validRanges_success() {
        when(idempotencyKeyGuard.findCached("k", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(organizationParameterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // PAR-15 (STRING, non-blank)
        GlobalParameter p15 = GlobalParameter.builder().paramKey("PAR-15").value("WEEKLY").version(1).build();
        when(globalParameterRepository.findByParamKey("PAR-15")).thenReturn(Optional.of(p15));
        ParameterResponseDto r15 = globalParameterService.update("PAR-15", new UpdateParameterRequestDto("DAILY", "Recalibrate daily"), "k", "admin");
        assertEquals("DAILY", r15.getValue());

        // PAR-19 (0..100%)
        GlobalParameter p19 = GlobalParameter.builder().paramKey("PAR-19").value(30).version(1).build();
        when(globalParameterRepository.findByParamKey("PAR-19")).thenReturn(Optional.of(p19));
        ParameterResponseDto r19Zero = globalParameterService.update("PAR-19", new UpdateParameterRequestDto(0, "No penalty"), "k", "admin");
        assertEquals(0, r19Zero.getValue());
        ParameterResponseDto r19Hundred = globalParameterService.update("PAR-19", new UpdateParameterRequestDto(100, "Full penalty"), "k", "admin");
        assertEquals(100, r19Hundred.getValue());

        // PAR-20 (1..168 hours)
        GlobalParameter p20 = GlobalParameter.builder().paramKey("PAR-20").value(48).version(1).build();
        when(globalParameterRepository.findByParamKey("PAR-20")).thenReturn(Optional.of(p20));
        ParameterResponseDto r20Min = globalParameterService.update("PAR-20", new UpdateParameterRequestDto(1, "Window 1h"), "k", "admin");
        assertEquals(1, r20Min.getValue());
        ParameterResponseDto r20Max = globalParameterService.update("PAR-20", new UpdateParameterRequestDto(168, "Window 168h"), "k", "admin");
        assertEquals(168, r20Max.getValue());

        // PAR-22 (1..20 challenges)
        GlobalParameter p22 = GlobalParameter.builder().paramKey("PAR-22").value(3).version(1).build();
        when(globalParameterRepository.findByParamKey("PAR-22")).thenReturn(Optional.of(p22));
        ParameterResponseDto r22Min = globalParameterService.update("PAR-22", new UpdateParameterRequestDto(1, "Daily limit 1"), "k", "admin");
        assertEquals(1, r22Min.getValue());
        ParameterResponseDto r22Max = globalParameterService.update("PAR-22", new UpdateParameterRequestDto(20, "Daily limit 20"), "k", "admin");
        assertEquals(20, r22Max.getValue());

        // PAR-23 (1..120 minutes)
        GlobalParameter p23 = GlobalParameter.builder().paramKey("PAR-23").value(15).version(1).build();
        when(globalParameterRepository.findByParamKey("PAR-23")).thenReturn(Optional.of(p23));
        ParameterResponseDto r23Min = globalParameterService.update("PAR-23", new UpdateParameterRequestDto(1, "Freshness 1m"), "k", "admin");
        assertEquals(1, r23Min.getValue());
        ParameterResponseDto r23Max = globalParameterService.update("PAR-23", new UpdateParameterRequestDto(120, "Freshness 120m"), "k", "admin");
        assertEquals(120, r23Max.getValue());
    }

    @Test
    @DisplayName("update with a composite value snapshots both the old and the new map")
    void update_compositeValue_snapshotsBothMaps() {
        // GIVEN a PAR-12 lives parameter updated with another map
        String key = "PAR-12";
        GlobalParameter param12 = GlobalParameter.builder()
                .paramKey(key)
                .value(Map.of("initial_lives", 3, "max_lives", 3))
                .version(1)
                .build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(Map.of("initial_lives", 5, "max_lives", 5))
                .reason("Lives rebalanced")
                .build();
        when(idempotencyKeyGuard.findCached("idem-map", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param12));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class))).thenAnswer(invocation -> {
            OrganizationParameter parameter = invocation.getArgument(0);
            parameter.setVersion(2);
            return parameter;
        });

        // WHEN
        globalParameterService.update(key, request, "idem-map", "admin");

        // THEN both composite snapshots keep every entry
        ArgumentCaptor<AdministrativeAuditEventDto> auditCaptor =
                ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(administrativeAuditPublisher).publish(auditCaptor.capture(), eq(ORGANIZATION_ID));
        AdministrativeAuditEventDto capturedAudit = auditCaptor.getValue();
        assertEquals(Map.of("initial_lives", 3, "max_lives", 3), capturedAudit.getOldValue());
        assertEquals(Map.of("initial_lives", 5, "max_lives", 5), capturedAudit.getNewValue());
    }

    @Test
    @DisplayName("update stores PAR-12 sent as 3.0 as the integer 3")
    void update_par12WholeDecimals_storesIntegers() {
        // GIVEN a PAR-12 update whose lives arrive as decimals
        String key = "PAR-12";
        GlobalParameter param12 = GlobalParameter.builder()
                .paramKey(key)
                .value(Map.of("initial_lives", 3, "max_lives", 3))
                .version(1)
                .build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(Map.of("initial_lives", 2.0, "max_lives", 5.0))
                .reason("Lives as decimals")
                .build();
        when(idempotencyKeyGuard.findCached("idem-whole", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param12));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        globalParameterService.update(key, request, "idem-whole", "admin");

        // THEN the saved value holds integers, so the GET and the event serve the same type
        ArgumentCaptor<OrganizationParameter> savedCaptor = ArgumentCaptor.forClass(OrganizationParameter.class);
        verify(organizationParameterRepository).saveAndFlush(savedCaptor.capture());
        assertEquals(Map.of("initial_lives", 2L, "max_lives", 5L), savedCaptor.getValue().getValue());
    }

    @Test
    @DisplayName("update with a null previous value snapshots a null old value")
    void update_nullPreviousValue_snapshotsNullOldValue() {
        // GIVEN a parameter whose current value is null
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key)
                .value(null)
                .version(1)
                .build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(5)
                .reason("Initial value")
                .build();
        when(idempotencyKeyGuard.findCached("idem-null", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        globalParameterService.update(key, request, "idem-null", "admin");

        // THEN the old value is null and the new one is the scalar snapshot
        ArgumentCaptor<AdministrativeAuditEventDto> auditCaptor =
                ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(administrativeAuditPublisher).publish(auditCaptor.capture(), eq(ORGANIZATION_ID));
        assertNull(auditCaptor.getValue().getOldValue());
        assertEquals(Map.of("value", 5), auditCaptor.getValue().getNewValue());
    }

    @Test
    @DisplayName("update tolerates a saved value that came back null and snapshots an empty map")
    void update_savedValueNull_snapshotsEmptyMap() {
        // GIVEN the repository returns an entity whose value is null after the flush
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder().paramKey(key).value(3).version(1).build();
        OrganizationParameter flushedWithoutValue = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID).paramKey(key).value(null).version(2).build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(5)
                .reason("Defensive snapshot")
                .build();
        when(idempotencyKeyGuard.findCached("idem-empty", ORGANIZATION_ID)).thenReturn(Optional.empty());
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class))).thenReturn(flushedWithoutValue);

        // WHEN
        globalParameterService.update(key, request, "idem-empty", "admin");

        // THEN the null new value is snapshotted as an empty map
        ArgumentCaptor<AdministrativeAuditEventDto> auditCaptor =
                ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(administrativeAuditPublisher).publish(auditCaptor.capture(), eq(ORGANIZATION_ID));
        assertEquals(Map.of("value", 3), auditCaptor.getValue().getOldValue());
        assertNotNull(auditCaptor.getValue().getNewValue());
        assertTrue(auditCaptor.getValue().getNewValue().isEmpty());
    }

    @Test
    @DisplayName("update with name and description does not change the shared catalogue when called in organization context")
    void update_withNameAndDescription_doesNotChangeTheSharedCatalogue() {
        // GIVEN
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key)
                .name("Old name")
                .description("Old description")
                .value(3)
                .version(1)
                .build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key)
                .name("Old name")
                .description("Old description")
                .valueType("INTEGER")
                .scope("ORGANIZATION")
                .build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .name("New name")
                .description("New description")
                .value(5)
                .reason("Updating metadata")
                .build();

        when(globalParameterRepository.findDefinitionForUpdate(key)).thenReturn(Optional.of(param));
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(definition));
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ParameterResponseDto response = globalParameterService.update(key, request, "idem-meta", "admin-1");

        // THEN
        assertNotNull(response);
        assertEquals("Old name", param.getName());
        assertEquals("Old description", param.getDescription());
        assertEquals("Old name", definition.getName());
        assertEquals("Old description", definition.getDescription());
        verify(parameterDefinitionRepository, never()).save(any());
        verify(globalParameterRepository, never()).save(any());
    }

    @Test
    @DisplayName("update without organization context syncs entity and definition metadata for platform")
    void update_platformWithoutOrganization_syncsSharedCatalogueMetadata() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key)
                .name("Old name")
                .description("Old description")
                .value(3)
                .version(1)
                .build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key)
                .name("Old name")
                .description("Old description")
                .valueType("INTEGER")
                .scope("PLATFORM")
                .build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .name("New name")
                .description("New description")
                .value(5)
                .reason("Updating metadata")
                .build();

        when(globalParameterRepository.findDefinitionForUpdate(key)).thenReturn(Optional.of(param));
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(globalParameterRepository.saveAndFlush(any(GlobalParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(definition));

        // WHEN
        ParameterResponseDto response = globalParameterService.update(key, request, "idem-platform-meta", "admin-1");

        // THEN
        assertNotNull(response);
        assertEquals("New name", param.getName());
        assertEquals("New description", param.getDescription());
        assertEquals("New name", definition.getName());
        assertEquals("New description", definition.getDescription());
        verify(parameterDefinitionRepository).save(definition);
        verify(globalParameterRepository).saveAndFlush(param);
        verify(globalParameterHistoryRepository).save(any(GlobalParameterHistory.class));
    }

    @Test
    @DisplayName("update of platform-scoped parameter without organization context succeeds")
    void update_platformParameterWithoutOrganization_allowsPlatformScopeUpdate() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "SYS-01";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key)
                .name("System Timeout")
                .description("Platform system timeout")
                .value(30)
                .version(2)
                .build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key)
                .name("System Timeout")
                .description("Platform system timeout")
                .valueType("INTEGER")
                .scope("PLATFORM")
                .build();
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(60)
                .reason("Bumping timeout for load")
                .build();

        when(globalParameterRepository.findDefinitionForUpdate(key)).thenReturn(Optional.of(param));
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(globalParameterRepository.saveAndFlush(any(GlobalParameter.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(definition));

        // WHEN
        ParameterResponseDto response = globalParameterService.update(key, request, null, "platform-admin");

        // THEN
        assertNotNull(response);
        assertEquals(60, response.getValue());
        assertEquals(3, response.getVersion());
        assertEquals("platform-admin", param.getUpdatedBy());
        verify(globalParameterRepository).saveAndFlush(param);
        verify(globalParameterHistoryRepository).save(any(GlobalParameterHistory.class));
        verify(parameterChangeRecorder).record(param, 30, null);
        verifyNoInteractions(auditRecorder);
    }

    @Test
    @DisplayName("findHistoryByKey without paging reads the whole platform history unpaged, newest first")
    void findHistoryByKeyArray_platformContext_returnsWholeHistoryWithPreviousValues() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-01";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(eq(key), argThat(Pageable::isUnpaged)))
                .thenReturn(new PageImpl<>(List.of(globalRow(key, 3, 30), globalRow(key, 2, 20),
                        globalRow(key, 1, 10))));
        when(globalParameterHistoryRepository.findTopByParamKeyAndVersionLessThanOrderByVersionDesc(key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        List<ParameterHistoryResponseDto> history = globalParameterService.findHistoryByKey(key);

        // THEN
        assertEquals(List.of(3, 2, 1), history.stream().map(ParameterHistoryResponseDto::getVersion).toList());
        assertEquals(20, history.get(0).getPreviousValue());
        assertEquals(10, history.get(1).getPreviousValue());
        assertNull(history.get(2).getPreviousValue());
        verifyNoInteractions(organizationParameterHistoryRepository);
    }

    @Test
    @DisplayName("findHistoryByKey without paging rejects an unknown platform key before reading any history")
    void findHistoryByKeyArray_platformUnknownKey_throwsParameterNotFoundException() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        when(globalParameterRepository.existsByParamKey("PAR-99")).thenReturn(false);

        // WHEN / THEN
        assertThrows(ParameterNotFoundException.class, () -> globalParameterService.findHistoryByKey("PAR-99"));
        verifyNoInteractions(globalParameterHistoryRepository, organizationParameterHistoryRepository);
    }

    @Test
    @DisplayName("findAll without paging returns every entry sorted by key, beyond the default page of 100")
    void findAllArray_moreThanOnePage_returnsWholeCatalogSortedByKey() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        List<GlobalParameter> unsorted = new ArrayList<>();
        for (int i = 105; i >= 1; i--) {
            unsorted.add(catalogParameter(String.format("PAR-%03d", i)));
        }
        when(globalParameterRepository.findAll()).thenReturn(unsorted);

        // WHEN
        List<ParameterResponseDto> whole = globalParameterService.findAll();
        PageDto<ParameterResponseDto> firstPage = globalParameterService.findAll(new ParameterCatalogQueryDto());

        // THEN
        assertEquals(105, whole.size());
        assertEquals("PAR-001", whole.getFirst().getKey());
        assertEquals("PAR-105", whole.getLast().getKey());
        assertEquals(whole.subList(0, 100).stream().map(ParameterResponseDto::getKey).toList(),
                firstPage.getContent().stream().map(ParameterResponseDto::getKey).toList());
        assertEquals(105, firstPage.getTotalElements());
        assertEquals(2, firstPage.getTotalPages());
    }

    @Test
    @DisplayName("findHistoryByKey without organization context retrieves platform history from GlobalParameterHistoryRepository")
    void findHistoryByKey_platformContext_returnsGlobalHistory() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-01";
        GlobalParameterHistory h1 = GlobalParameterHistory.builder()
                .paramKey(key)
                .version(1)
                .value(10)
                .reason("Initial")
                .updatedBy("seed")
                .updatedAt(LocalDateTime.now().minusDays(2))
                .build();
        GlobalParameterHistory h2 = GlobalParameterHistory.builder()
                .paramKey(key)
                .version(2)
                .value(20)
                .reason("Bumped")
                .updatedBy("admin")
                .updatedAt(LocalDateTime.now().minusDays(1))
                .build();

        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(h2, h1), PageRequest.of(0, 10), 2));
        when(globalParameterHistoryRepository.findTopByParamKeyAndVersionLessThanOrderByVersionDesc(key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        List<ParameterHistoryResponseDto> history =
                globalParameterService.findHistoryByKey(key, new PageQueryDto()).getContent();

        // THEN
        assertNotNull(history);
        assertEquals(2, history.size());
        assertEquals(2, history.get(0).getVersion());
        assertEquals(10, history.get(0).getPreviousValue());
        assertEquals(1, history.get(1).getVersion());
        assertNull(history.get(1).getPreviousValue());
        verify(globalParameterHistoryRepository).findByParamKeyOrderByVersionDesc(eq(key), any(Pageable.class));
        verifyNoInteractions(organizationParameterHistoryRepository);
    }

    @Test
    @DisplayName("findHistoryByKey for the platform takes the oldest row's previous value from the predecessor lookup")
    void findHistoryByKey_platformPageBoundary_usesPredecessorLookup() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-01";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(globalRow(key, 5, 50), globalRow(key, 4, 40)),
                        PageRequest.of(0, 2), 5));
        when(globalParameterHistoryRepository.findTopByParamKeyAndVersionLessThanOrderByVersionDesc(key, 4))
                .thenReturn(Optional.of(globalRow(key, 3, 30)));

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(
                key, PageQueryDto.builder().page(0).size(2).build());

        // THEN
        assertEquals(40, page.getContent().get(0).getPreviousValue());
        assertEquals(30, page.getContent().get(1).getPreviousValue());
        assertEquals(5, page.getTotalElements());
        assertEquals(3, page.getTotalPages());
    }

    @Test
    @DisplayName("findHistoryByKey for the platform returns previous_value null on the very first version")
    void findHistoryByKey_platformLastPage_firstVersionHasNullPrevious() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-01";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(globalRow(key, 1, 10)), PageRequest.of(2, 2), 5));
        when(globalParameterHistoryRepository.findTopByParamKeyAndVersionLessThanOrderByVersionDesc(key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(
                key, PageQueryDto.builder().page(2).size(2).build());

        // THEN
        assertEquals(1, page.getContent().size());
        assertNull(page.getContent().getFirst().getPreviousValue());
    }

    @Test
    @DisplayName("findHistoryByKey for the platform with a page past the end skips the lookup and keeps totals")
    void findHistoryByKey_platformPagePastEnd_returnsEmptyContentWithTotals() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-01";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);
        when(globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(9, 10), 2));

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(
                key, PageQueryDto.builder().page(9).build());

        // THEN
        assertTrue(page.getContent().isEmpty());
        assertEquals(2, page.getTotalElements());
        assertEquals(1, page.getTotalPages());
        verify(globalParameterHistoryRepository, never())
                .findTopByParamKeyAndVersionLessThanOrderByVersionDesc(anyString(), any());
    }

    @Test
    @DisplayName("findHistoryByKey for the platform throws not found for an unknown key")
    void findHistoryByKey_platformUnknownKey_throwsParameterNotFoundException() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        when(globalParameterRepository.existsByParamKey("PAR-99")).thenReturn(false);

        // WHEN & THEN
        assertThrows(ParameterNotFoundException.class,
                () -> globalParameterService.findHistoryByKey("PAR-99", new PageQueryDto()));
        verifyNoInteractions(globalParameterHistoryRepository);
    }

    @Test
    @DisplayName("findHistoryByKey for the platform skips the existence check for PAR-26 and never answers not found")
    void findHistoryByKey_platformPar26WithoutDefinition_returnsHistoryWithoutNotFound() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        String key = "PAR-26";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(false);
        when(globalParameterHistoryRepository.findByParamKeyOrderByVersionDesc(eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(globalRow(key, 2, "b"), globalRow(key, 1, "a")),
                        PageRequest.of(0, 10), 2));
        when(globalParameterHistoryRepository.findTopByParamKeyAndVersionLessThanOrderByVersionDesc(key, 1))
                .thenReturn(Optional.empty());

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(key, new PageQueryDto());

        // THEN
        assertEquals(2, page.getContent().size());
        assertEquals("a", page.getContent().getFirst().getPreviousValue());
    }

    @Test
    @DisplayName("findHistoryByKey for an organization skips the existence check for PAR-26 and never answers not found")
    void findHistoryByKey_organizationPar26WithoutDefinition_returnsHistoryWithoutNotFound() {
        // GIVEN
        String key = "PAR-26";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(false);
        when(organizationParameterHistoryRepository.findAllByOrganizationIdAndParamKeyOrderByVersionDesc(
                eq(ORGANIZATION_ID), eq(key), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        // WHEN
        PageDto<ParameterHistoryResponseDto> page = globalParameterService.findHistoryByKey(key, new PageQueryDto());

        // THEN
        assertTrue(page.getContent().isEmpty());
        assertEquals(0, page.getTotalElements());
    }

    @Test
    @DisplayName("deleteByKey removes only the organization override and never touches the shared catalogue")
    void deleteByKey_existingOverride_removesOnlyTheOverride() {
        // GIVEN
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key).name("Test param").status("CONFIRMED").value(3).version(1).build();
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID).paramKey(key).value(8).version(4).build();
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, key))
                .thenReturn(Optional.of(override));

        // WHEN
        ParameterResponseDto response = globalParameterService.deleteByKey(key, "admin-1");

        // THEN: the shared rows keep their status and are never saved
        assertNotNull(response);
        assertEquals("CONFIRMED", param.getStatus());
        assertEquals(3, response.getValue());
        verify(organizationParameterRepository).delete(override);
        verify(globalParameterRepository, never()).saveAndFlush(any());
        verify(globalParameterRepository, never()).save(any());
        verify(parameterDefinitionRepository, never()).save(any());
        verifyNoInteractions(globalParameterHistoryRepository);

        ArgumentCaptor<OrganizationParameterHistory> historyCaptor =
                ArgumentCaptor.forClass(OrganizationParameterHistory.class);
        verify(organizationParameterHistoryRepository).save(historyCaptor.capture());
        OrganizationParameterHistory recorded = historyCaptor.getValue();
        assertEquals(ORGANIZATION_ID, recorded.getOrganizationId());
        assertEquals(5, recorded.getVersion());
        assertEquals(3, recorded.getValue());
        assertEquals("OVERRIDE_REMOVED", recorded.getReason());

        verify(parameterChangeRecorder).record(any(GlobalParameter.class), eq(8), eq(ORGANIZATION_ID));
        ArgumentCaptor<AdministrativeAuditEventDto> auditCaptor =
                ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(administrativeAuditPublisher).publish(auditCaptor.capture(), eq(ORGANIZATION_ID));
        assertEquals(AuditActions.PARAMETER_DELETED, auditCaptor.getValue().getAction());
        assertEquals("OrganizationParameter", auditCaptor.getValue().getTarget());
        assertEquals(Map.of("value", 8), auditCaptor.getValue().getOldValue());
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        AuditRecord entry = record.getValue();
        assertEquals(ORGANIZATION_ID, entry.getOrganizationId());
        assertEquals(AuditActions.PARAMETER_DELETED, entry.getEventType());
        assertEquals(AuditEntityTypes.GLOBAL_PARAMETER, entry.getEntityType());
        assertEquals(key, entry.getEntityKey());
        assertEquals("Test param", entry.getEntityLabel());
        assertEquals(8, entry.getOldValue());
        assertEquals(3, entry.getNewValue());
        assertEquals("OVERRIDE_REMOVED", entry.getReason());
        assertEquals("admin-1", entry.getActorId());
        assertEquals("ADMIN", entry.getActorRole());
        assertEquals(AuditActorKind.PERSON, entry.getActorKind());
        assertNull(entry.getActorName());
    }

    @Test
    @DisplayName("deleteByKey keeps the revision of the removal in the response, the event and the next reads")
    void deleteByKey_existingOverride_keepsTheRevisionOfTheRemoval() {
        // GIVEN: default v1, override v4
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key).name("Test param").status("CONFIRMED").value(3).version(1).build();
        OrganizationParameter override = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID).paramKey(key).value(8).version(4).build();
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, key))
                .thenReturn(Optional.of(override));
        // the history the removal saved is what the database returns afterwards
        when(organizationParameterHistoryRepository.save(any(OrganizationParameterHistory.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ParameterResponseDto deleted = globalParameterService.deleteByKey(key, "admin-1");

        // THEN: response and event agree on version 5
        ArgumentCaptor<OrganizationParameterHistory> saved =
                ArgumentCaptor.forClass(OrganizationParameterHistory.class);
        verify(organizationParameterHistoryRepository).save(saved.capture());
        ArgumentCaptor<GlobalParameter> event = ArgumentCaptor.forClass(GlobalParameter.class);
        verify(parameterChangeRecorder).record(event.capture(), eq(8), eq(ORGANIZATION_ID));
        assertEquals(5, event.getValue().getVersion());
        assertEquals(5, saved.getValue().getVersion());
        assertEquals(5, deleted.getVersion());
        assertEquals(3, deleted.getValue());

        // AND: later reads keep version 5 while the override is gone
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, key))
                .thenReturn(Optional.empty());
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(ORGANIZATION_ID, key))
                .thenReturn(Optional.of(saved.getValue()));
        when(organizationParameterHistoryRepository.findLatestByOrganizationId(ORGANIZATION_ID))
                .thenReturn(List.of(saved.getValue()));
        when(globalParameterRepository.findAll()).thenReturn(List.of(param));
        assertEquals(5, globalParameterService.findByKey(key).getVersion());
        assertEquals(5, globalParameterService.findAll(new ParameterCatalogQueryDto()).getContent().get(0).getVersion());
        assertEquals(3, globalParameterService.findByKey(key).getValue());
    }

    @Test
    @DisplayName("deleteByKey without an override answers 409 and never deprecates the shared parameter")
    void deleteByKey_organizationKeyWithoutOverride_isRejectedWithoutChanges() {
        // GIVEN
        String key = "PAR-13";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key).name("Test param").status("CONFIRMED").value(3).version(1).build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key).name("Test param").parameterType("COURSE").valueType("INTEGER")
                .defaultValue(3).status("ACTIVE").scope("ORGANIZATION").build();
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, key)).thenReturn(Optional.empty());
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(definition));

        // WHEN
        BackofficeException ex = assertThrows(BackofficeException.class,
                () -> globalParameterService.deleteByKey(key, "admin-1"));

        // THEN
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals(BackofficeErrorCode.CONFLICT, ex.getErrorCode());
        assertEquals("CONFIRMED", param.getStatus());
        assertEquals("ACTIVE", definition.getStatus());
        verify(globalParameterRepository, never()).saveAndFlush(any());
        verify(parameterDefinitionRepository, never()).save(any());
        verifyNoInteractions(globalParameterHistoryRepository, parameterChangeRecorder,
                administrativeAuditPublisher);
    }

    @Test
    @DisplayName("deleteByKey of a platform-owned key from an organization answers 403 and changes nothing")
    void deleteByKey_platformKeyWithoutOverride_isForbiddenWithoutChanges() {
        // GIVEN
        String key = "PAR-24";
        GlobalParameter param = GlobalParameter.builder()
                .paramKey(key).name("Session timeout").status("CONFIRMED").value(15).version(1).build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey(key).name("Session timeout").parameterType("SYSTEM").valueType("INTEGER")
                .defaultValue(15).status("ACTIVE").scope("PLATFORM").build();
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(param));
        when(organizationParameterRepository.findForUpdate(ORGANIZATION_ID, key)).thenReturn(Optional.empty());
        when(parameterDefinitionRepository.findById(key)).thenReturn(Optional.of(definition));

        // WHEN
        BackofficeException ex = assertThrows(BackofficeException.class,
                () -> globalParameterService.deleteByKey(key, "admin-1"));

        // THEN
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertEquals("CONFIRMED", param.getStatus());
        verify(globalParameterRepository, never()).saveAndFlush(any());
        verify(parameterDefinitionRepository, never()).save(any());
        verifyNoInteractions(globalParameterHistoryRepository, parameterChangeRecorder,
                administrativeAuditPublisher);
    }

    @Test
    @DisplayName("deleteByKey throws ParameterNotFoundException when parameter does not exist")
    void deleteByKey_nonExistingKey_throwsParameterNotFoundException() {
        // GIVEN
        String key = "PAR-99";
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.empty());

        // WHEN / THEN
        ParameterNotFoundException ex = assertThrows(
                ParameterNotFoundException.class,
                () -> globalParameterService.deleteByKey(key, "admin-1")
        );
        assertEquals("Parameter not found with key: PAR-99", ex.getMessage());
        verify(globalParameterRepository, never()).saveAndFlush(any());
        verifyNoInteractions(administrativeAuditPublisher);
    }

    @Test
    @DisplayName("validateOrganizationDomains should accept valid domains without touching the repositories")
    void validateOrganizationDomains_validDomains_doesNotThrow() {
        // GIVEN
        List<String> domains = List.of("frc.utn.edu.ar", "utn.edu.ar");

        // WHEN
        globalParameterService.validateOrganizationDomains(domains);

        // THEN
        verifyNoInteractions(organizationParameterRepository, parameterValidationService);
    }

    @Test
    @DisplayName("validateOrganizationDomains should reject a domain that breaks the PAR-26 rules")
    void validateOrganizationDomains_invalidDomain_throwsInvalidParameterValueException() {
        // GIVEN
        List<String> domains = List.of("Not A Domain");

        // WHEN / THEN
        assertThrows(InvalidParameterValueException.class,
                () -> globalParameterService.validateOrganizationDomains(domains));
        verifyNoInteractions(organizationParameterRepository, parameterValidationService);
    }

    @Test
    @DisplayName("initializeOrganizationDomains records a SYSTEM audit entry on first seed and stays idempotent")
    void initializeOrganizationDomains_newOrganization_recordsSystemAudit() {
        // GIVEN
        List<String> domains = List.of("frc.utn.edu.ar");
        GlobalParameter platformParam = GlobalParameter.builder()
                .paramKey("PAR-26").version(2).name("Institutional email domains").build();
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-26").name("Institutional email domains")
                .valueType("ARRAY").parameterType("SYSTEM").build();
        OrganizationParameter savedOverride = OrganizationParameter.builder()
                .organizationId(ORGANIZATION_ID).paramKey("PAR-26")
                .value(domains).version(3).updatedBy("SYSTEM").build();
        when(organizationParameterRepository.findByOrganizationIdAndParamKey(ORGANIZATION_ID, "PAR-26"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(savedOverride));
        when(globalParameterRepository.findByParamKey("PAR-26")).thenReturn(Optional.of(platformParam));
        when(organizationParameterHistoryRepository
                .findTopByOrganizationIdAndParamKeyOrderByVersionDesc(ORGANIZATION_ID, "PAR-26"))
                .thenReturn(Optional.empty());
        when(organizationParameterRepository.saveAndFlush(any(OrganizationParameter.class)))
                .thenReturn(savedOverride);
        when(parameterDefinitionRepository.findById("PAR-26")).thenReturn(Optional.of(definition));

        // WHEN
        globalParameterService.initializeOrganizationDomains(ORGANIZATION_ID, domains);
        globalParameterService.initializeOrganizationDomains(ORGANIZATION_ID, List.of("ignored.edu.ar"));

        // THEN
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(captor.capture());
        AuditRecord recorded = captor.getValue();
        assertEquals(ORGANIZATION_ID, recorded.getOrganizationId());
        assertEquals(AuditActions.PARAMETER_CHANGED, recorded.getEventType());
        assertEquals(AuditEntityTypes.GLOBAL_PARAMETER, recorded.getEntityType());
        assertEquals("PAR-26", recorded.getEntityKey());
        assertEquals("Institutional email domains", recorded.getEntityLabel());
        assertEquals("SYSTEM", recorded.getActorId());
        assertNull(recorded.getActorRole());
        assertEquals(AuditActorKind.SYSTEM, recorded.getActorKind());
        assertNull(recorded.getOldValue());
        assertEquals(domains, recorded.getNewValue());
        assertEquals("Initial organization email domain rules", recorded.getReason());
    }
}

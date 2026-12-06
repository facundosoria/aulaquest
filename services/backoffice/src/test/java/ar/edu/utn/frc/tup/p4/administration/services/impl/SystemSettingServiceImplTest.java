package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.settings.SystemSettingResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationSystemSetting;
import ar.edu.utn.frc.tup.p4.administration.entities.SystemSetting;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationSystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.SystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ReportLimits;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of {@link SystemSettingServiceImpl} (HU19, S3-10).
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("SystemSettingServiceImpl")
class SystemSettingServiceImplTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    /** Stored text of the SYS-05 seed. */
    private static final String LIMITS_SEED = "{\"min_days\": 7, \"default_days\": 30, \"max_days\": 180}";

    /** Acting admin. */
    private static final String ADMIN_ID = "admin-1";

    /** Mocked repository. */
    @Mock
    private SystemSettingRepository repository;

    /** Mocked organization override repository. */
    @Mock
    private OrganizationSystemSettingRepository organizationRepository;

    /** Mocked audit publisher. */
    @Mock
    private AdministrativeAuditPublisher auditPublisher;

    /** Transactional audit entry boundary. */
    @Mock
    private AuditRecorder auditRecorder;

    /** Mocked global parameters, where PAR-26 (the SYS-06 domains) lives. */
    @Mock
    private GlobalParameterService globalParameterService;

    /** Service under test, with a real ObjectMapper. */
    private SystemSettingServiceImpl service;

    /**
     * Builds the service before each test.
     */
    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        service = new SystemSettingServiceImpl(
                repository, organizationRepository, auditPublisher, globalParameterService, new ObjectMapper(),
                auditRecorder);
        org.mockito.Mockito.lenient().when(repository.findForUpdate(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> repository.findById(invocation.getArgument(0)));
        org.mockito.Mockito.lenient().when(organizationRepository.findAllByOrganizationId(ORGANIZATION_ID))
                .thenReturn(List.of());
        org.mockito.Mockito.lenient().when(organizationRepository.findForUpdate(
                ORGANIZATION_ID, "SYS-03")).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(organizationRepository.findForUpdate(
                ORGANIZATION_ID, "SYS-05")).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(organizationRepository.findForUpdate(
                ORGANIZATION_ID, "SYS-06")).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(organizationRepository.findForUpdate(
                ORGANIZATION_ID, "SYS-07")).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(organizationRepository.findForUpdate(
                ORGANIZATION_ID, "SYS-01")).thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(organizationRepository.saveAndFlush(any(OrganizationSystemSetting.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static SystemSetting setting(String key, String value, String valueType) {
        return SystemSetting.builder()
                .settingKey(key)
                .name(key)
                .value(value)
                .valueType(valueType)
                .version(1)
                .build();
    }

    private static ParameterResponseDto par26(List<String> domains, int version) {
        return ParameterResponseDto.builder()
                .key("PAR-26")
                .value(domains)
                .version(version)
                .build();
    }

    @Test
    @DisplayName("findAll returns text values as text and JSON values as objects")
    void findAll_textAndJsonSettings_returnsWireValues() {
        // GIVEN
        when(repository.findAllByOrderBySettingKeyAsc()).thenReturn(List.of(
                setting("SYS-03", "dd/MM/yyyy HH:mm", SystemSetting.TYPE_TEXT),
                setting("SYS-05", LIMITS_SEED, SystemSetting.TYPE_JSON)));

        // WHEN
        List<SystemSettingResponseDto> settings = service.findAll();

        // THEN
        assertEquals(2, settings.size());
        assertEquals("SYS-03", settings.get(0).getKey());
        assertEquals("dd/MM/yyyy HH:mm", settings.get(0).getValue());
        assertEquals(Map.of("min_days", 7, "default_days", 30, "max_days", 180), settings.get(1).getValue());
        assertEquals(1, settings.get(1).getVersion());
    }

    @Test
    @DisplayName("findAll prefers only the active organization's setting override")
    void findAll_organizationOverride_returnsScopedValue() {
        // GIVEN
        SystemSetting defaultSetting = setting("SYS-03", "dd/MM/yyyy", SystemSetting.TYPE_TEXT);
        OrganizationSystemSetting override = OrganizationSystemSetting.builder()
                .organizationId(ORGANIZATION_ID)
                .settingKey("SYS-03")
                .value("yyyy-MM-dd")
                .version(4)
                .build();
        when(repository.findAllByOrderBySettingKeyAsc()).thenReturn(List.of(defaultSetting));
        when(organizationRepository.findAllByOrganizationId(ORGANIZATION_ID)).thenReturn(List.of(override));

        // WHEN
        List<SystemSettingResponseDto> settings = service.findAll();

        // THEN
        assertEquals(1, settings.size());
        assertEquals("yyyy-MM-dd", settings.getFirst().getValue());
        assertEquals(4, settings.getFirst().getVersion());
        verify(organizationRepository).findAllByOrganizationId(ORGANIZATION_ID);
    }

    @Test
    @DisplayName("findAll answers SYS-06 with the domains and the version of PAR-26")
    void findAll_sys06_answersPar26Domains() {
        // GIVEN the stored SYS-06 row is a stale seed and PAR-26 holds what users-service enforces
        when(repository.findAllByOrderBySettingKeyAsc()).thenReturn(List.of(
                setting("SYS-06", "[\"institucion.edu\"]", SystemSetting.TYPE_JSON)));
        when(globalParameterService.findByKey("PAR-26"))
                .thenReturn(par26(List.of("frc.utn.edu.ar", "gmail.com"), 3));

        // WHEN
        List<SystemSettingResponseDto> settings = service.findAll();

        // THEN
        assertEquals(1, settings.size());
        assertEquals("SYS-06", settings.get(0).getKey());
        assertEquals(List.of("frc.utn.edu.ar", "gmail.com"), settings.get(0).getValue());
        assertEquals(3, settings.get(0).getVersion());
    }

    @Test
    @DisplayName("findAll uses unrestricted domains when PAR-26 has no organization override")
    void findAll_sys06WithoutPar26Override_returnsEmptyDomains() {
        // GIVEN the effective PAR-26 value is empty when no organization override exists
        when(repository.findAllByOrderBySettingKeyAsc()).thenReturn(List.of(
                setting("SYS-06", "[\"institucion.edu\"]", SystemSetting.TYPE_JSON)));
        when(globalParameterService.findByKey("PAR-26")).thenReturn(par26(List.of(), 0));

        // WHEN
        List<SystemSettingResponseDto> settings = service.findAll();

        // THEN
        assertEquals(List.of(), settings.get(0).getValue());
        assertEquals(0, settings.get(0).getVersion());
    }

    @Test
    @DisplayName("findAll returns an unreadable JSON value as its raw text")
    void findAll_corruptJson_returnsRawText() {
        // GIVEN
        when(repository.findAllByOrderBySettingKeyAsc())
                .thenReturn(List.of(setting("SYS-05", "{broken", SystemSetting.TYPE_JSON)));

        // WHEN
        List<SystemSettingResponseDto> settings = service.findAll();

        // THEN
        assertEquals("{broken", settings.get(0).getValue());
    }

    @Test
    @DisplayName("update saves the new value with its author and audits old and new values")
    void update_newValue_savesAndAudits() {
        // GIVEN
        SystemSetting current = setting("SYS-03", "dd/MM/yyyy HH:mm", SystemSetting.TYPE_TEXT);
        when(repository.findById("SYS-03")).thenReturn(Optional.of(current));
        // WHEN
        SystemSettingResponseDto result = service.update("SYS-03", "yyyy-MM-dd", ADMIN_ID);

        // THEN
        assertEquals("yyyy-MM-dd", result.getValue());
        assertEquals(2, result.getVersion());
        ArgumentCaptor<OrganizationSystemSetting> saved = ArgumentCaptor.forClass(OrganizationSystemSetting.class);
        verify(organizationRepository).saveAndFlush(saved.capture());
        assertEquals(ORGANIZATION_ID, saved.getValue().getOrganizationId());
        assertEquals(ADMIN_ID, saved.getValue().getUpdatedBy());
        assertNotNull(saved.getValue().getUpdatedAt());

        ArgumentCaptor<AdministrativeAuditEventDto> event = ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(auditPublisher).publish(event.capture(), org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID));
        assertEquals(AuditActions.SYSTEM_SETTING_CHANGED, event.getValue().getAction());
        assertEquals(SystemSettingServiceImpl.AUDIT_TARGET, event.getValue().getTarget());
        assertEquals("SYS-03", event.getValue().getTargetKey());
        assertEquals(Map.of("value", "dd/MM/yyyy HH:mm"), event.getValue().getOldValue());
        assertEquals(Map.of("value", "yyyy-MM-dd"), event.getValue().getNewValue());
        assertEquals(ADMIN_ID, event.getValue().getActorId());
        assertEquals("ADMIN", event.getValue().getActorRole());
        ArgumentCaptor<AuditRecord> record = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder).record(record.capture());
        AuditRecord entry = record.getValue();
        assertEquals(ORGANIZATION_ID, entry.getOrganizationId());
        assertEquals(AuditActions.SYSTEM_SETTING_CHANGED, entry.getEventType());
        assertEquals(AuditEntityTypes.SYSTEM_SETTING, entry.getEntityType());
        assertEquals("SYS-03", entry.getEntityKey());
        assertEquals(current.getName(), entry.getEntityLabel());
        assertEquals("dd/MM/yyyy HH:mm", entry.getOldValue());
        assertEquals("yyyy-MM-dd", entry.getNewValue());
        assertEquals(ADMIN_ID, entry.getActorId());
        assertEquals("ADMIN", entry.getActorRole());
        assertEquals(AuditActorKind.PERSON, entry.getActorKind());
        assertNull(entry.getActorName());
        assertNull(entry.getReason());
    }

    @Test
    @DisplayName("update stores SYS-05 as snake_case JSON and audits it field by field")
    void update_reportLimits_storesJsonAndAuditsFields() {
        // GIVEN
        SystemSetting current = setting("SYS-05", LIMITS_SEED, SystemSetting.TYPE_JSON);
        when(repository.findById("SYS-05")).thenReturn(Optional.of(current));

        // WHEN
        SystemSettingResponseDto result = service.update(
                "SYS-05", Map.of("min_days", 7, "default_days", 14, "max_days", 180), ADMIN_ID);

        // THEN
        assertEquals(LIMITS_SEED, current.getValue());
        assertEquals(Map.of("min_days", 7, "default_days", 14, "max_days", 180), result.getValue());
        ArgumentCaptor<OrganizationSystemSetting> saved = ArgumentCaptor.forClass(OrganizationSystemSetting.class);
        verify(organizationRepository).saveAndFlush(saved.capture());
        assertEquals("{\"min_days\": 7, \"default_days\": 14, \"max_days\": 180}", saved.getValue().getValue());
        ArgumentCaptor<AdministrativeAuditEventDto> event = ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(auditPublisher).publish(event.capture(), org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID));
        assertEquals(30, event.getValue().getOldValue().get("default_days"));
        assertEquals(14, event.getValue().getNewValue().get("default_days"));
    }

    @Test
    @DisplayName("update of SYS-06 saves the domains in PAR-26, normalized, and leaves the SYS-06 row alone")
    void update_validDomainsSys06_savesInPar26() {
        // GIVEN
        when(globalParameterService.findByKey("PAR-26")).thenReturn(par26(List.of("frc.utn.edu.ar"), 1));
        when(globalParameterService.update(eq("PAR-26"), any(UpdateParameterRequestDto.class), isNull(), eq(ADMIN_ID)))
                .thenReturn(par26(List.of("frc.utn.edu.ar", "gmail.com"), 2));

        // WHEN
        SystemSettingResponseDto result = service.update(
                "SYS-06", List.of(" FRC.utn.edu.ar ", "gmail.com", "gmail.com"), ADMIN_ID);

        // THEN
        ArgumentCaptor<UpdateParameterRequestDto> request = ArgumentCaptor.forClass(UpdateParameterRequestDto.class);
        verify(globalParameterService).update(eq("PAR-26"), request.capture(), isNull(), eq(ADMIN_ID));
        assertEquals(List.of("frc.utn.edu.ar", "gmail.com"), request.getValue().getValue());
        assertEquals("Changed from system setting SYS-06", request.getValue().getReason());
        assertEquals("SYS-06", result.getKey());
        assertEquals(List.of("frc.utn.edu.ar", "gmail.com"), result.getValue());
        assertEquals(2, result.getVersion());
        verify(repository, never()).saveAndFlush(any());
        // PAR-26 already audits the change; a second event would report it twice.
        verifyNoInteractions(auditPublisher, auditRecorder);
    }

    @Test
    @DisplayName("update of SYS-06 with the domains PAR-26 already has creates no new version")
    void update_sameDomainsSys06_isNoOp() {
        // GIVEN
        when(globalParameterService.findByKey("PAR-26"))
                .thenReturn(par26(List.of("frc.utn.edu.ar", "gmail.com"), 4));

        // WHEN
        SystemSettingResponseDto result = service.update("SYS-06", List.of("frc.utn.edu.ar", "gmail.com"), ADMIN_ID);

        // THEN
        assertEquals(4, result.getVersion());
        verify(globalParameterService, never()).update(any(), any(), any(), any());
    }

    @Test
    @DisplayName("update of SYS-06 rejects an invalid domain before touching PAR-26")
    void update_invalidDomainSys06_throwsAndSavesNothing() {
        // WHEN / THEN
        assertThrows(InvalidParameterValueException.class,
                () -> service.update("SYS-06", List.of("not a domain"), ADMIN_ID));
        verify(globalParameterService, never()).update(any(), any(), any(), any());
    }

    @Test
    @DisplayName("update of SYS-06 creates an organization override from the unrestricted value")
    void update_sys06WithoutPar26Override_createsOrganizationDomains() {
        // GIVEN the no-override PAR-26 value is unrestricted
        when(globalParameterService.findByKey("PAR-26")).thenReturn(par26(List.of(), 0));
        when(globalParameterService.update(eq("PAR-26"), any(UpdateParameterRequestDto.class), isNull(), eq(ADMIN_ID)))
                .thenReturn(par26(List.of("frc.utn.edu.ar"), 1));

        // WHEN
        SystemSettingResponseDto result = service.update("SYS-06", List.of("frc.utn.edu.ar"), ADMIN_ID);

        // THEN
        assertEquals(List.of("frc.utn.edu.ar"), result.getValue());
        assertEquals(1, result.getVersion());
        verify(globalParameterService).update(eq("PAR-26"), any(UpdateParameterRequestDto.class), isNull(), eq(ADMIN_ID));
    }

    @Test
    @DisplayName("update stores a SYS-07 logo as a JSON string and answers its data URL")
    void update_validLogoSys07_savesJsonStringAndAnswersDataUrl() {
        // GIVEN
        String logo = "data:image/png;base64,iVBORw0KGgoAAAAA";
        SystemSetting current = setting("SYS-07", "null", SystemSetting.TYPE_JSON);
        when(repository.findById("SYS-07")).thenReturn(Optional.of(current));

        // WHEN
        SystemSettingResponseDto result = service.update("SYS-07", logo, ADMIN_ID);

        // THEN
        assertEquals(logo, result.getValue());
        assertEquals(2, result.getVersion());
        ArgumentCaptor<OrganizationSystemSetting> saved = ArgumentCaptor.forClass(OrganizationSystemSetting.class);
        verify(organizationRepository).saveAndFlush(saved.capture());
        assertEquals("\"" + logo + "\"", saved.getValue().getValue());
        verify(auditPublisher).publish(any(), org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("update with a null SYS-07 removes the logo and answers null")
    void update_nullLogoSys07_storesJsonNullAndAnswersNull() {
        // GIVEN
        SystemSetting current = setting("SYS-07", "\"data:image/png;base64,iVBORw0KGgoAAAAA\"",
                SystemSetting.TYPE_JSON);
        when(repository.findById("SYS-07")).thenReturn(Optional.of(current));

        // WHEN
        SystemSettingResponseDto result = service.update("SYS-07", null, ADMIN_ID);

        // THEN
        assertNull(result.getValue());
        ArgumentCaptor<OrganizationSystemSetting> saved = ArgumentCaptor.forClass(OrganizationSystemSetting.class);
        verify(organizationRepository).saveAndFlush(saved.capture());
        assertEquals("null", saved.getValue().getValue());
    }

    @Test
    @DisplayName("update with the current value saves nothing and audits nothing")
    void update_sameValue_isNoOp() {
        // GIVEN
        SystemSetting current = setting("SYS-01", "es", SystemSetting.TYPE_TEXT);
        when(repository.findById("SYS-01")).thenReturn(Optional.of(current));

        // WHEN
        SystemSettingResponseDto result = service.update("SYS-01", "es", ADMIN_ID);

        // THEN
        assertEquals(1, result.getVersion());
        verify(repository, never()).saveAndFlush(any());
        verify(organizationRepository, never()).saveAndFlush(any());
        verifyNoInteractions(auditPublisher, auditRecorder);
    }

    @Test
    @DisplayName("update of a missing key answers not found naming the system setting")
    void update_missingKey_throwsNotFound() {
        // GIVEN
        when(repository.findForUpdate("SYS-99")).thenReturn(Optional.empty());

        // WHEN
        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                () -> service.update("SYS-99", "es", ADMIN_ID));

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals("System setting not found with key: SYS-99", ex.getReason());
        verifyNoInteractions(auditPublisher);
    }

    @Test
    @DisplayName("update with a value that breaks its rule changes nothing")
    void update_invalidValue_throwsAndKeepsValue() {
        // GIVEN
        SystemSetting current = setting("SYS-01", "es", SystemSetting.TYPE_TEXT);
        when(repository.findForUpdate("SYS-01")).thenReturn(Optional.of(current));

        // WHEN
        InvalidParameterValueException ex = assertThrows(InvalidParameterValueException.class,
                () -> service.update("SYS-01", "fr", ADMIN_ID));

        // THEN
        assertEquals("Value for SYS-01 must be es, en or pt", ex.getMessage());
        assertEquals("es", current.getValue());
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(auditPublisher);
    }

    @Test
    @DisplayName("update without an acting user names the missing header and touches nothing")
    void update_blankActor_throwsMissingHeader() {
        // GIVEN
        String actorId = " ";

        // WHEN
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update("SYS-01", "en", actorId));

        // THEN
        assertEquals("Missing required header X-User-Id", ex.getMessage());
        verifyNoInteractions(repository, auditPublisher);
    }

    @Test
    @DisplayName("update without an actor id rejects a null header too")
    void update_nullActor_throwsMissingHeader() {
        // GIVEN / WHEN
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update("SYS-01", "en", null));

        // THEN
        assertEquals("Missing required header X-User-Id", ex.getMessage());
        verifyNoInteractions(repository, auditPublisher);
    }

    @Test
    @DisplayName("update with an actor id longer than updated_by answers 400 before touching the base")
    void update_tooLongActor_throwsBeforeSaving() {
        // GIVEN
        String actorId = "a".repeat(SystemSettingServiceImpl.ACTOR_MAX_LENGTH + 1);

        // WHEN
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update("SYS-01", "en", actorId));

        // THEN
        assertEquals("Header X-User-Id must be at most 100 characters", ex.getMessage());
        verifyNoInteractions(repository, auditPublisher);
    }

    @Test
    @DisplayName("update accepts an actor id exactly as long as updated_by")
    void update_actorAtMaxLength_storesActor() {
        // GIVEN
        String actorId = "a".repeat(SystemSettingServiceImpl.ACTOR_MAX_LENGTH);
        SystemSetting current = setting("SYS-01", "es", SystemSetting.TYPE_TEXT);
        when(repository.findById("SYS-01")).thenReturn(Optional.of(current));

        // WHEN
        service.update("SYS-01", "en", actorId);

        // THEN
        ArgumentCaptor<OrganizationSystemSetting> saved = ArgumentCaptor.forClass(OrganizationSystemSetting.class);
        verify(organizationRepository).saveAndFlush(saved.capture());
        assertEquals(actorId, saved.getValue().getUpdatedBy());
        ArgumentCaptor<AdministrativeAuditEventDto> event = ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(auditPublisher).publish(event.capture(), org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID));
        assertEquals(actorId, event.getValue().getActorId());
    }

    @Test
    @DisplayName("update stores and audits the actor id without surrounding blanks")
    void update_paddedActor_storesTrimmedActor() {
        // GIVEN
        SystemSetting current = setting("SYS-01", "es", SystemSetting.TYPE_TEXT);
        when(repository.findById("SYS-01")).thenReturn(Optional.of(current));

        // WHEN
        service.update("SYS-01", "en", "  " + ADMIN_ID + " ");

        // THEN
        ArgumentCaptor<OrganizationSystemSetting> saved = ArgumentCaptor.forClass(OrganizationSystemSetting.class);
        verify(organizationRepository).saveAndFlush(saved.capture());
        assertEquals(ADMIN_ID, saved.getValue().getUpdatedBy());
        ArgumentCaptor<AdministrativeAuditEventDto> event = ArgumentCaptor.forClass(AdministrativeAuditEventDto.class);
        verify(auditPublisher).publish(event.capture(), org.mockito.ArgumentMatchers.eq(ORGANIZATION_ID));
        assertEquals(ADMIN_ID, event.getValue().getActorId());
    }

    @Test
    @DisplayName("update saved by another admin first answers conflict and audits nothing")
    void update_concurrentSave_throwsConflict() {
        // GIVEN
        SystemSetting current = setting("SYS-01", "es", SystemSetting.TYPE_TEXT);
        when(repository.findById("SYS-01")).thenReturn(Optional.of(current));
        when(organizationRepository.saveAndFlush(any(OrganizationSystemSetting.class))).thenThrow(
                new ObjectOptimisticLockingFailureException(OrganizationSystemSetting.class, "SYS-01"));

        // WHEN
        BusinessConflictException ex = assertThrows(BusinessConflictException.class,
                () -> service.update("SYS-01", "en", ADMIN_ID));

        // THEN
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("System setting SYS-01 was modified by another user; reload and try again", ex.getReason());
        verifyNoInteractions(auditPublisher);
    }

    @Test
    @DisplayName("findOrganizationLogo reads the catalog SYS-07 when the organization has no override")
    void findOrganizationLogo_catalogValue_returnsTheDataUrl() {
        // GIVEN
        when(repository.findById("SYS-07")).thenReturn(Optional.of(setting(
                "SYS-07", "\"data:image/png;base64,AAAA\"", SystemSetting.TYPE_JSON)));
        when(organizationRepository.findByOrganizationIdAndSettingKey(ORGANIZATION_ID, "SYS-07"))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<String> logo = service.findOrganizationLogo(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("data:image/png;base64,AAAA"), logo);
    }

    @Test
    @DisplayName("findOrganizationLogo prefers the logo the organization uploaded")
    void findOrganizationLogo_override_winsOverTheCatalog() {
        // GIVEN
        when(repository.findById("SYS-07")).thenReturn(Optional.of(setting("SYS-07", "null", SystemSetting.TYPE_JSON)));
        OrganizationSystemSetting override = new OrganizationSystemSetting();
        override.setValue("\"data:image/png;base64,BBBB\"");
        when(organizationRepository.findByOrganizationIdAndSettingKey(ORGANIZATION_ID, "SYS-07"))
                .thenReturn(Optional.of(override));

        // WHEN
        Optional<String> logo = service.findOrganizationLogo(ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("data:image/png;base64,BBBB"), logo);
    }

    @Test
    @DisplayName("findOrganizationLogo answers empty when the logo is null (no logo configured)")
    void findOrganizationLogo_nullValue_returnsEmpty() {
        // GIVEN
        when(repository.findById("SYS-07")).thenReturn(Optional.of(setting("SYS-07", "null", SystemSetting.TYPE_JSON)));
        when(organizationRepository.findByOrganizationIdAndSettingKey(ORGANIZATION_ID, "SYS-07"))
                .thenReturn(Optional.empty());

        // WHEN / THEN
        assertEquals(Optional.empty(), service.findOrganizationLogo(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("findOrganizationLogo answers empty when SYS-07 is missing from the catalog")
    void findOrganizationLogo_missingSetting_returnsEmpty() {
        // GIVEN
        when(repository.findById("SYS-07")).thenReturn(Optional.empty());

        // WHEN / THEN
        assertEquals(Optional.empty(), service.findOrganizationLogo(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("findOrganizationLogo answers empty without an organization")
    void findOrganizationLogo_nullOrganization_returnsEmpty() {
        // GIVEN / WHEN / THEN
        assertEquals(Optional.empty(), service.findOrganizationLogo(null));
    }

    @Test
    @DisplayName("findReportLimits reads the stored SYS-05")
    void findReportLimits_storedValue_returnsIt() {
        // GIVEN
        when(repository.findById("SYS-05")).thenReturn(Optional.of(setting(
                "SYS-05", "{\"min_days\": 3, \"default_days\": 15, \"max_days\": 90}", SystemSetting.TYPE_JSON)));

        // WHEN
        ReportLimits limits = service.findReportLimits();

        // THEN
        assertEquals(new ReportLimits(3, 15, 90), limits);
    }

    @Test
    @DisplayName("findReportLimits falls back to the defaults when SYS-05 is missing")
    void findReportLimits_missing_returnsDefaults() {
        // GIVEN
        when(repository.findById("SYS-05")).thenReturn(Optional.empty());

        // WHEN / THEN
        assertSame(ReportLimits.DEFAULTS, service.findReportLimits());
    }

    @Test
    @DisplayName("findReportLimits falls back to the defaults when SYS-05 cannot be read")
    void findReportLimits_corruptJson_returnsDefaults() {
        // GIVEN
        when(repository.findById("SYS-05"))
                .thenReturn(Optional.of(setting("SYS-05", "{broken", SystemSetting.TYPE_JSON)));

        // WHEN / THEN
        assertSame(ReportLimits.DEFAULTS, service.findReportLimits());
    }

    @Test
    @DisplayName("findReportLimits falls back to the defaults when SYS-05 breaks its rule")
    void findReportLimits_invalidLimits_returnsDefaults() {
        // GIVEN
        when(repository.findById("SYS-05")).thenReturn(Optional.of(setting(
                "SYS-05", "{\"min_days\": 90, \"default_days\": 15, \"max_days\": 30}", SystemSetting.TYPE_JSON)));

        // WHEN / THEN
        assertSame(ReportLimits.DEFAULTS, service.findReportLimits());
    }

    @Test
    @DisplayName("findSettingValueForOrganization prefers organization override over catalog value")
    void findSettingValueForOrganization_override_winsOverCatalog() {
        // GIVEN
        when(repository.findById(SystemSettingService.TIME_ZONE_SETTING))
                .thenReturn(Optional.of(setting("SYS-02", "America/Argentina/Buenos_Aires", SystemSetting.TYPE_TEXT)));
        OrganizationSystemSetting override = new OrganizationSystemSetting();
        override.setValue("America/Argentina/Cordoba");
        when(organizationRepository.findByOrganizationIdAndSettingKey(
                ORGANIZATION_ID, SystemSettingService.TIME_ZONE_SETTING))
                .thenReturn(Optional.of(override));

        // WHEN
        Optional<String> zone = service.findSettingValueForOrganization(
                SystemSettingService.TIME_ZONE_SETTING, ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("America/Argentina/Cordoba"), zone);
    }

    @Test
    @DisplayName("findSettingValueForOrganization returns catalog value when no override exists")
    void findSettingValueForOrganization_noOverride_returnsCatalog() {
        // GIVEN
        when(repository.findById(SystemSettingService.TIME_ZONE_SETTING))
                .thenReturn(Optional.of(setting("SYS-02", "America/Argentina/Buenos_Aires", SystemSetting.TYPE_TEXT)));
        when(organizationRepository.findByOrganizationIdAndSettingKey(
                ORGANIZATION_ID, SystemSettingService.TIME_ZONE_SETTING))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<String> zone = service.findSettingValueForOrganization(
                SystemSettingService.TIME_ZONE_SETTING, ORGANIZATION_ID);

        // THEN
        assertEquals(Optional.of("America/Argentina/Buenos_Aires"), zone);
    }

    @Test
    @DisplayName("findSettingValueForOrganization returns empty when key or organization is missing")
    void findSettingValueForOrganization_missingInputs_returnsEmpty() {
        // GIVEN
        when(repository.findById("SYS-99")).thenReturn(Optional.empty());

        // WHEN / THEN
        assertEquals(Optional.empty(), service.findSettingValueForOrganization("SYS-99", ORGANIZATION_ID));
        assertEquals(Optional.empty(),
                service.findSettingValueForOrganization(SystemSettingService.TIME_ZONE_SETTING, null));
        assertEquals(Optional.empty(), service.findSettingValueForOrganization(" ", ORGANIZATION_ID));
    }
}

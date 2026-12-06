package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertNotificationRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertSystemEvaluator;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualNoticeService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AlertEvaluatorServiceImpl}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for AlertEvaluatorServiceImpl")
class AlertEvaluatorServiceImplTest {

    private static final String COURSE_ID = "CS-101";

    @Mock
    private AlertThresholdRepository alertThresholdRepository;

    @Mock
    private AlertBreachTracker breachTracker;

    @Mock
    private AlertRepository alertRepository;

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private AlertSystemEvaluator alertSystemEvaluator;

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ManualNoticeService manualNoticeService;

    /** Administrative audit boundary. */
    @Mock
    private AlertAuditor alertAuditor;

    /** Isolated mapper for audit-specific service tests. */
    @Mock
    private ModelMapper auditModelMapper;

    /** Isolated persistence engine for success and failure ordering. */
    @Mock
    private AlertEvaluationEngine auditEngine;

    /** Isolated notification collaborator, unused by manual resolution. */
    @Mock
    private AlertNotificationDispatcher auditNotificationDispatcher;

    /** Fully isolated service for the new audit failure scenarios. */
    @InjectMocks
    private AlertEvaluatorServiceImpl auditService;

    private ModelMapper modelMapper;

    private AlertEvaluatorServiceImpl alertEvaluatorService;

    @BeforeEach
    void setUp() {
        RequestContextHolder.resetRequestAttributes();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        modelMapper = new ModelMapper();
        final AlertNotificationDispatcher alertNotificationDispatcher = new AlertNotificationDispatcher(
                cohortSummaryQuery,
                manualNoticeService
        );
        alertEvaluatorService = new AlertEvaluatorServiceImpl(
                alertThresholdRepository,
                alertRepository,
                reportScopeResolver,
                tenantContext,
                modelMapper,
                new AlertEvaluationEngine(alertRepository, breachTracker),
                alertSystemEvaluator,
                alertNotificationDispatcher,
                alertAuditor
        );
    }

    @Test
    @DisplayName("evaluateThreshold: null thresholdId throws IllegalArgumentException")
    void evaluateThreshold_nullThresholdId_throwsException() {
        // GIVEN
        final BigDecimal metric = BigDecimal.TEN;

        // WHEN
        final Executable action = () -> alertEvaluatorService.evaluateThreshold(null, metric);

        // THEN
        assertThrows(IllegalArgumentException.class, action);
    }

    @Test
    @DisplayName("evaluateThreshold: null metricValue throws IllegalArgumentException")
    void evaluateThreshold_nullMetricValue_throwsException() {
        // GIVEN
        final UUID id = UUID.randomUUID();

        // WHEN
        final Executable action = () -> alertEvaluatorService.evaluateThreshold(id, null);

        // THEN
        assertThrows(IllegalArgumentException.class, action);
    }

    @Test
    @DisplayName("evaluateThreshold: threshold not found throws ResourceNotFoundException")
    void evaluateThreshold_notFound_throwsResourceNotFound() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(id)).thenReturn(Optional.empty());

        // WHEN
        final Executable action = () -> alertEvaluatorService.evaluateThreshold(id, BigDecimal.TEN);

        // THEN
        assertThrows(ResourceNotFoundException.class, action);
    }

    @Test
    @DisplayName("evaluateThreshold: disabled threshold returns empty optional")
    void evaluateThreshold_disabledThreshold_returnsEmpty() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                id, AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(25), false,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(id)).thenReturn(Optional.of(threshold));

        // WHEN
        final Optional<AlertResponseDto> result = alertEvaluatorService.evaluateThreshold(id, BigDecimal.valueOf(40));

        // THEN
        assertFalse(result.isPresent());
        verify(reportScopeResolver).resolve(null);
    }

    @Test
    @DisplayName("evaluateThreshold: applies admin scope before querying repository")
    void evaluateThreshold_courseScope_appliesScopeBeforeRepository() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                id, AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(25), false,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(id)).thenReturn(Optional.of(threshold));

        // WHEN
        alertEvaluatorService.evaluateThreshold(id, BigDecimal.valueOf(40));

        // THEN
        final InOrder inOrder = inOrder(reportScopeResolver, alertThresholdRepository);
        inOrder.verify(reportScopeResolver).resolve(null);
        inOrder.verify(alertThresholdRepository).findByIdAndDeletedAtIsNull(id);
    }

    @Test
    @DisplayName("evaluateThreshold: value below min triggers new ACTIVE alert")
    void evaluateThreshold_valueBelowMin_triggersActiveAlert() {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                thresholdId, AlertIndicator.CSAT_SATISFACTION, COURSE_ID,
                BigDecimal.valueOf(70), null, true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        final BigDecimal observedValue = BigDecimal.valueOf(65);

        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(thresholdId)).thenReturn(Optional.of(threshold));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(thresholdId, COURSE_ID, AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());

        final Alert savedAlert = new Alert();
        savedAlert.setId(UUID.randomUUID());
        savedAlert.setThreshold(threshold);
        savedAlert.setIndicator(threshold.getIndicator());
        savedAlert.setCourseId(threshold.getCourseId());
        savedAlert.setCurrentValue(observedValue);
        savedAlert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.save(any(Alert.class))).thenReturn(savedAlert);

        // WHEN
        final Optional<AlertResponseDto> result = alertEvaluatorService.evaluateThreshold(thresholdId, observedValue);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals(observedValue, result.get().getCurrentValue());
        verify(alertRepository).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluateThreshold: value above max triggers new ACTIVE alert")
    void evaluateThreshold_valueAboveMax_triggersActiveAlert() {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                thresholdId, AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(25), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        final BigDecimal observedValue = BigDecimal.valueOf(32);

        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(thresholdId)).thenReturn(Optional.of(threshold));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(thresholdId, COURSE_ID, AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());

        final Alert savedAlert = new Alert();
        savedAlert.setId(UUID.randomUUID());
        savedAlert.setThreshold(threshold);
        savedAlert.setIndicator(threshold.getIndicator());
        savedAlert.setCourseId(threshold.getCourseId());
        savedAlert.setCurrentValue(observedValue);
        savedAlert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.save(any(Alert.class))).thenReturn(savedAlert);

        // WHEN
        final Optional<AlertResponseDto> result = alertEvaluatorService.evaluateThreshold(thresholdId, observedValue);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        verify(alertRepository).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluateThreshold: existing active alert and breach continues updates active alert")
    void evaluateThreshold_existingActiveAlertAndBreachContinues_updatesActiveAlert() {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                thresholdId, AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        final Alert existingActive = new Alert();
        existingActive.setId(UUID.randomUUID());
        existingActive.setThreshold(threshold);
        existingActive.setIndicator(threshold.getIndicator());
        existingActive.setCourseId(COURSE_ID);
        existingActive.setCurrentValue(BigDecimal.valueOf(22));
        existingActive.setStatus(AlertStatus.ACTIVE);

        final BigDecimal newObservedValue = BigDecimal.valueOf(28);

        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(thresholdId)).thenReturn(Optional.of(threshold));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(thresholdId, COURSE_ID, AlertStatus.ACTIVE))
                .thenReturn(Optional.of(existingActive));
        when(alertRepository.save(existingActive)).thenReturn(existingActive);

        // WHEN
        final Optional<AlertResponseDto> result = alertEvaluatorService.evaluateThreshold(thresholdId, newObservedValue);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals(newObservedValue, existingActive.getCurrentValue());
        verify(alertRepository).save(existingActive);
    }

    @Test
    @DisplayName("evaluateThreshold: value back in range resolves active alert")
    void evaluateThreshold_valueBackInRange_resolvesActiveAlert() {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                thresholdId, AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        final Alert existingActive = new Alert();
        existingActive.setId(UUID.randomUUID());
        existingActive.setThreshold(threshold);
        existingActive.setIndicator(threshold.getIndicator());
        existingActive.setCourseId(COURSE_ID);
        existingActive.setCurrentValue(BigDecimal.valueOf(25));
        existingActive.setStatus(AlertStatus.ACTIVE);

        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(thresholdId)).thenReturn(Optional.of(threshold));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(thresholdId, COURSE_ID, AlertStatus.ACTIVE))
                .thenReturn(Optional.of(existingActive));
        when(alertRepository.save(existingActive)).thenReturn(existingActive);

        // WHEN
        final Optional<AlertResponseDto> result = alertEvaluatorService.evaluateThreshold(thresholdId, BigDecimal.valueOf(15));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.RESOLVED, result.get().getStatus());
        assertEquals(AlertStatus.RESOLVED, existingActive.getStatus());
        assertNotNull(existingActive.getResolvedAt());
        verify(alertRepository).save(existingActive);
        verifyNoInteractions(alertAuditor);
    }

    @Test
    @DisplayName("evaluateIndicator: null indicator throws IllegalArgumentException")
    void evaluateIndicator_nullIndicator_throwsException() {
        // GIVEN

        // WHEN
        final Executable action = () -> alertEvaluatorService.evaluateIndicator(null, COURSE_ID, BigDecimal.TEN);

        // THEN
        assertThrows(IllegalArgumentException.class, action);
    }

    @Test
    @DisplayName("evaluateIndicator: null metricValue throws IllegalArgumentException")
    void evaluateIndicator_nullMetricValue_throwsException() {
        // GIVEN

        // WHEN
        final Executable action = () -> alertEvaluatorService.evaluateIndicator(AlertIndicator.FAILURE_RATE, COURSE_ID, null);

        // THEN
        assertThrows(IllegalArgumentException.class, action);
    }

    @Test
    @DisplayName("evaluateIndicator: matches indicator and courseId evaluates and returns alerts")
    void evaluateIndicator_matchesIndicatorAndCourse_evaluates() {
        // GIVEN
        final AlertThreshold t1 = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(t1));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(any(), any(), eq(AlertStatus.ACTIVE)))
                .thenReturn(Optional.empty());

        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setThreshold(t1);
        alert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.save(any(Alert.class))).thenReturn(alert);

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, COURSE_ID, BigDecimal.valueOf(30));

        // THEN
        assertNotNull(results);
        assertEquals(1, results.size());
        verify(reportScopeResolver).resolve(COURSE_ID);
    }

    @Test
    @DisplayName("evaluateIndicator: applies course scope before querying repository")
    void evaluateIndicator_courseScope_appliesScopeBeforeRepository() {
        // GIVEN
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of());

        // WHEN
        alertEvaluatorService.evaluateIndicator(AlertIndicator.FAILURE_RATE, COURSE_ID, BigDecimal.valueOf(30));

        // THEN
        final InOrder inOrder = inOrder(reportScopeResolver, alertThresholdRepository);
        inOrder.verify(reportScopeResolver).resolve(COURSE_ID);
        inOrder.verify(alertThresholdRepository).findByEnabledTrueAndDeletedAtIsNull();
    }

    @Test
    @DisplayName("evaluateIndicator: skips thresholds with different indicators")
    void evaluateIndicator_differentIndicator_skipsEvaluation() {
        // GIVEN
        final AlertThreshold t1 = buildThreshold(
                UUID.randomUUID(), AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(t1));

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, COURSE_ID, BigDecimal.valueOf(30));

        // THEN
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("getAlerts: delegates to engine with applied scope and returns DTOs")
    void getAlerts_validFilter_appliesScopeAndReturnsDtos() {
        // GIVEN
        final Alert a1 = new Alert();
        a1.setId(UUID.randomUUID());
        a1.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.findByStatusAndCourseIdOrderByTriggeredAtDesc(AlertStatus.ACTIVE, COURSE_ID))
                .thenReturn(List.of(a1));

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.getAlerts(AlertStatus.ACTIVE, COURSE_ID);

        // THEN
        assertNotNull(results);
        assertEquals(1, results.size());
        final InOrder inOrder = inOrder(reportScopeResolver, alertRepository);
        inOrder.verify(reportScopeResolver).resolve(COURSE_ID);
        inOrder.verify(alertRepository).findByStatusAndCourseIdOrderByTriggeredAtDesc(AlertStatus.ACTIVE, COURSE_ID);
    }

    @Test
    @DisplayName("getAlerts: empty list returns empty without errors")
    void getAlerts_noMatchingAlerts_returnsEmptyList() {
        // GIVEN
        when(alertRepository.findAllByOrderByTriggeredAtDesc()).thenReturn(List.of());

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.getAlerts(null, null);

        // THEN
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("getAlertsPage: applies scope and maps page metadata to AlertPageDto")
    void getAlertsPage_validFilter_mapsPageToDto() {
        // GIVEN
        final Alert a1 = new Alert();
        a1.setId(UUID.randomUUID());
        a1.setStatus(AlertStatus.ACTIVE);
        final Pageable pageable = PageRequest.of(1, 10);
        final Page<Alert> page = new PageImpl<>(List.of(a1), pageable, 21);
        when(alertRepository.findByStatusAndCourseIdOrderByTriggeredAtDesc(AlertStatus.ACTIVE, COURSE_ID, pageable))
                .thenReturn(page);

        // WHEN
        final AlertPageDto result = alertEvaluatorService.getAlertsPage(AlertStatus.ACTIVE, COURSE_ID, pageable);

        // THEN
        assertNotNull(result);
        assertEquals(1, result.getItems().size());
        assertEquals(1, result.getPage());
        assertEquals(10, result.getSize());
        assertEquals(21L, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
        final InOrder inOrder = inOrder(reportScopeResolver, alertRepository);
        inOrder.verify(reportScopeResolver).resolve(COURSE_ID);
        inOrder.verify(alertRepository).findByStatusAndCourseIdOrderByTriggeredAtDesc(AlertStatus.ACTIVE, COURSE_ID, pageable);
    }

    @Test
    @DisplayName("resolveAlert: null alertId throws IllegalArgumentException")
    void resolveAlert_nullAlertId_throwsException() {
        // GIVEN

        // WHEN
        final Executable action = () -> alertEvaluatorService.resolveAlert(null);

        // THEN
        assertThrows(IllegalArgumentException.class, action);
        verifyNoInteractions(alertAuditor);
    }

    @Test
    @DisplayName("resolveAlert: alert not found throws ResourceNotFoundException")
    void resolveAlert_notFound_throwsException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        when(alertRepository.findById(alertId)).thenReturn(Optional.empty());

        // WHEN
        final Executable action = () -> alertEvaluatorService.resolveAlert(alertId);

        // THEN
        assertThrows(ResourceNotFoundException.class, action);
        verifyNoInteractions(alertAuditor);
    }

    @Test
    @DisplayName("resolveAlert: an alert of another organization is not found and stays active")
    void resolveAlert_otherOrganization_throwsNotFoundWithoutResolving() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setOrganizationId(TestOrganizations.OTHER_ORGANIZATION_ID);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCourseId(COURSE_ID);
        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        final Executable action = () -> alertEvaluatorService.resolveAlert(alertId);

        // THEN
        assertThrows(ResourceNotFoundException.class, action);
        assertEquals(AlertStatus.ACTIVE, alert.getStatus());
        verify(alertRepository, never()).save(any(Alert.class));
        verifyNoInteractions(alertAuditor);
    }

    @Test
    @DisplayName("resolveAlert: missing organization is rejected before reading an alert")
    void resolveAlert_withoutOrganizationContext_failsBeforeReadingAlert() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();

        // WHEN
        final Executable action = () -> alertEvaluatorService.resolveAlert(UUID.randomUUID());

        // THEN
        assertThrows(ResponseStatusException.class, action);
        verify(alertRepository, never()).findById(any(UUID.class));
    }

    @Test
    @DisplayName("resolveAlert: applies admin scope before querying repository")
    void resolveAlert_existingAlert_appliesScopeBeforeRepository() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setStatus(AlertStatus.RESOLVED);
        alert.setCourseId(COURSE_ID);
        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        alertEvaluatorService.resolveAlert(alertId);

        // THEN
        final InOrder inOrder = inOrder(reportScopeResolver, alertRepository);
        inOrder.verify(reportScopeResolver).resolve(null);
        inOrder.verify(alertRepository).findById(alertId);
    }

    @Test
    @DisplayName("resolveAlert: already resolved alert returns directly")
    void resolveAlert_alreadyResolved_returnsDirectly() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setStatus(AlertStatus.RESOLVED);
        alert.setCourseId(COURSE_ID);
        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.resolveAlert(alertId);

        // THEN
        assertNotNull(result);
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        verify(reportScopeResolver).resolve(null);
        verifyNoInteractions(alertAuditor);
    }

    @Test
    @DisplayName("resolveAlert: active alert is marked resolved with preserved details")
    void resolveAlert_activeAlert_marksResolvedAndPreservesDetails() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCourseId(COURSE_ID);
        alert.setDetails("Breach detected on failure rate");

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.save(alert)).thenReturn(alert);

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.resolveAlert(alertId);

        // THEN
        assertNotNull(result);
        assertEquals(AlertStatus.RESOLVED, alert.getStatus());
        assertNotNull(alert.getResolvedAt());
        assertTrue(alert.getDetails().contains("Breach detected on failure rate"));
        assertTrue(alert.getDetails().contains("Alert resolved manually by administrator"));
        verify(alertRepository).save(alert);
        InOrder auditOrder = inOrder(alertRepository, alertAuditor);
        auditOrder.verify(alertRepository).save(alert);
        auditOrder.verify(alertAuditor).resolved(alert, AlertStatus.ACTIVE);
    }

    @Test
    @DisplayName("evaluateAll: delegates to AlertSystemEvaluator")
    void evaluateAll_delegatesToSystemEvaluator() {
        // GIVEN
        final AlertResponseDto dto = new AlertResponseDto();
        dto.setId(UUID.randomUUID());
        when(alertSystemEvaluator.evaluateAll()).thenReturn(List.of(dto));

        // WHEN
        final List<AlertResponseDto> result = alertEvaluatorService.evaluateAll();

        // THEN
        assertNotNull(result);
        assertEquals(1, result.size());
        verify(alertSystemEvaluator).evaluateAll();
    }

    @Test
    @DisplayName("evaluateOrganization: delegates with the trusted organization context")
    void evaluateOrganization_withOrganizationContext_delegatesForThatOrganization() {
        // GIVEN
        UUID organizationId = TestOrganizations.ORGANIZATION_ID;
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        AlertResponseDto dto = new AlertResponseDto();
        when(alertSystemEvaluator.evaluateOrganization(organizationId)).thenReturn(List.of(dto));

        // WHEN
        List<AlertResponseDto> result = alertEvaluatorService.evaluateOrganization();

        // THEN
        assertEquals(List.of(dto), result);
        verify(alertSystemEvaluator).evaluateOrganization(organizationId);
    }

    @Test
    @DisplayName("evaluateOrganization: a platform request without organization is not allowed")
    void evaluateOrganization_withoutOrganizationContext_throwsNotFound() {
        // GIVEN: no organization header in the request context
        RequestContextHolder.resetRequestAttributes();

        // WHEN / THEN
        assertThrows(ResponseStatusException.class, () -> alertEvaluatorService.evaluateOrganization());
        verify(alertSystemEvaluator, never()).evaluateOrganization(any());
    }

    @Test
    @DisplayName("scheduledEvaluation: invokes evaluateAll and logs outcome")
    void scheduledEvaluation_onCronTrigger_invokesEvaluateAll() {
        // GIVEN
        when(alertSystemEvaluator.evaluateAll()).thenReturn(List.of());

        // WHEN
        alertEvaluatorService.scheduledEvaluation();

        // THEN
        verify(alertSystemEvaluator).evaluateAll();
    }

    @Test
    @DisplayName("evaluateIndicator: global threshold with null requested course is skipped")
    void evaluateIndicator_globalThresholdNullRequestedCourse_skipsEvaluation() {
        // GIVEN
        final AlertThreshold global = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(global));

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, null, BigDecimal.valueOf(30));

        // THEN
        assertNotNull(results);
        assertTrue(results.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluateIndicator: global threshold resolves the requested course and evaluates")
    void evaluateIndicator_globalThresholdWithRequestedCourse_evaluates() {
        // GIVEN
        final AlertThreshold global = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(global));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(any(), eq("C-9"), eq(AlertStatus.ACTIVE)))
                .thenReturn(Optional.empty());

        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setThreshold(global);
        alert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.save(any(Alert.class))).thenReturn(alert);

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, "  C-9  ", BigDecimal.valueOf(30));

        // THEN
        assertNotNull(results);
        assertEquals(1, results.size());
        verify(reportScopeResolver).resolve("  C-9  ");
    }

    @Test
    @DisplayName("evaluateIndicator: course threshold with null requested course is skipped")
    void evaluateIndicator_courseThresholdNullRequestedCourse_skipsEvaluation() {
        // GIVEN
        final AlertThreshold scoped = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(scoped));

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, null, BigDecimal.valueOf(30));

        // THEN
        assertTrue(results.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluateIndicator: course threshold mismatch is skipped")
    void evaluateIndicator_courseThresholdMismatch_skipsEvaluation() {
        // GIVEN
        final AlertThreshold scoped = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(scoped));

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, "OTHER-COURSE", BigDecimal.valueOf(30));

        // THEN
        assertTrue(results.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("getAlerts: repository returns null maps to empty list")
    void getAlerts_repositoryReturnsNull_returnsEmptyList() {
        // GIVEN
        when(alertRepository.findAllByOrderByTriggeredAtDesc()).thenReturn(null);

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.getAlerts(null, null);

        // THEN
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("scheduledEvaluation: non-empty results are logged and evaluation still delegated")
    void scheduledEvaluation_nonEmptyResults_delegatesAndLogs() {
        // GIVEN
        final AlertResponseDto dto = new AlertResponseDto();
        dto.setId(UUID.randomUUID());
        when(alertSystemEvaluator.evaluateAll()).thenReturn(List.of(dto));

        // WHEN
        alertEvaluatorService.scheduledEvaluation();

        // THEN
        verify(alertSystemEvaluator).evaluateAll();
    }

    @Test
    @DisplayName("evaluateThreshold: enabled threshold with null courseId evaluates against null course")
    void evaluateThreshold_enabledNullCourseId_evaluatesAgainstNullCourse() {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final AlertThreshold threshold = buildThreshold(
                thresholdId, AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByIdAndDeletedAtIsNull(thresholdId)).thenReturn(Optional.of(threshold));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(thresholdId, null, AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());
        final Alert saved = new Alert();
        saved.setId(UUID.randomUUID());
        saved.setThreshold(threshold);
        saved.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.save(any(Alert.class))).thenReturn(saved);

        // WHEN
        final Optional<AlertResponseDto> result =
                alertEvaluatorService.evaluateThreshold(thresholdId, BigDecimal.valueOf(30));

        // THEN
        assertTrue(result.isPresent());
        verify(alertRepository).findByThresholdIdAndCourseIdAndStatus(thresholdId, null, AlertStatus.ACTIVE);
    }

    @Test
    @DisplayName("evaluateIndicator: requested course matches threshold course ignoring case")
    void evaluateIndicator_courseDiffersOnlyInCase_evaluates() {
        // GIVEN
        final AlertThreshold scoped = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of(scoped));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                scoped.getId(), COURSE_ID, AlertStatus.ACTIVE)).thenReturn(Optional.empty());

        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setThreshold(scoped);
        alert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.save(any(Alert.class))).thenReturn(alert);

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.evaluateIndicator(
                AlertIndicator.FAILURE_RATE, COURSE_ID.toLowerCase(), BigDecimal.valueOf(30));

        // THEN
        assertEquals(1, results.size());
        verify(reportScopeResolver).resolve(COURSE_ID.toLowerCase());
    }

    @Test
    @DisplayName("getAlerts: blank course is ignored and filters by status only")
    void getAlerts_blankCourse_filtersByStatusOnly() {
        // GIVEN
        when(alertRepository.findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE))
                .thenReturn(List.of(new Alert()));

        // WHEN
        final List<AlertResponseDto> results = alertEvaluatorService.getAlerts(AlertStatus.ACTIVE, "   ");

        // THEN
        assertEquals(1, results.size());
        verify(alertRepository).findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE);
    }

    @Test
    @DisplayName("resolveAlert: active alert with null details uses the default resolution message")
    void resolveAlert_activeAlertNullDetails_setsDefaultMessage() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setId(alertId);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCourseId(COURSE_ID);
        alert.setDetails(null);

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.save(alert)).thenReturn(alert);

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.resolveAlert(alertId);

        // THEN
        assertNotNull(result);
        assertEquals("Alert resolved manually by administrator", alert.getDetails());
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
    }

    @Test
    @DisplayName("notifyAlert: missing organization is rejected before reading an alert")
    void notifyAlert_withoutOrganizationContext_failsBeforeReadingAlert() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();

        // WHEN / THEN
        assertThrows(ResponseStatusException.class,
                () -> alertEvaluatorService.notifyAlert(UUID.randomUUID(), null));
        verify(alertRepository, never()).findById(any(UUID.class));
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("notifyAlert: null alertId throws IllegalArgumentException")
    void notifyAlert_nullAlertId_throwsIllegalArgumentException() {
        // GIVEN
        final UUID alertId = null;

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, action);
        assertEquals("Alert ID must not be null", ex.getMessage());
    }

    @Test
    @DisplayName("notifyAlert: alert not found throws ResourceNotFoundException")
    void notifyAlert_alertNotFound_throwsResourceNotFoundException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        when(alertRepository.findById(alertId)).thenReturn(Optional.empty());

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, action);
        assertTrue(ex.getMessage().contains("Alert not found with ID: " + alertId));
    }

    @Test
    @DisplayName("notifyAlert: alert status not ACTIVE throws ResponseStatusException with BAD_REQUEST")
    void notifyAlert_alertStatusResolved_throwsBadRequestException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setStatus(AlertStatus.RESOLVED);
        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Only active alerts can be notified"));
    }

    @Test
    @DisplayName("notifyAlert: alert without courseId throws BAD_REQUEST and does not mark notified")
    void notifyAlert_alertWithoutCourseId_throwsBadRequestException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(null);
        alert.setStatus(AlertStatus.ACTIVE);

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Alert must be associated with a course"));
        verify(alertRepository, never()).markNotified(any(), any(), any());
    }

    @Test
    @DisplayName("notifyAlert: alert with blank courseId throws BAD_REQUEST and does not mark notified")
    void notifyAlert_alertWithBlankCourseId_throwsBadRequestException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId("   ");
        alert.setStatus(AlertStatus.ACTIVE);

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Alert must be associated with a course"));
        verify(alertRepository, never()).markNotified(any(), any(), any());
    }

    @Test
    @DisplayName("notifyAlert: alert already notified throws ResponseStatusException with CONFLICT")
    void notifyAlert_alertAlreadyNotified_throwsConflictException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setNotifiedAt(OffsetDateTime.now(ZoneOffset.UTC).minusHours(1));
        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Alert has already been notified"));
    }

    @Test
    @DisplayName("notifyAlert: concurrent update returns 0 rows throws BusinessConflictException")
    void notifyAlert_concurrentConflictOnMarkNotified_throwsConflictException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setStatus(AlertStatus.ACTIVE);

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(0);

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final BusinessConflictException ex = assertThrows(BusinessConflictException.class, action);
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Alert has already been notified or is no longer active"));
    }

    @Test
    @DisplayName("notifyAlert: valid request with explicit student IDs dispatches notices and updates alert")
    void notifyAlert_validRequestWithExplicitStudentIds_dispatchesNoticesAndUpdatesAlert() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCurrentValue(BigDecimal.valueOf(25.0));

        final UUID student1 = UUID.randomUUID();
        final UUID student2 = UUID.randomUUID();
        final AlertNotificationRequestDto request = AlertNotificationRequestDto.builder()
                .studentIds(List.of(student1, student2))
                .reason("Aviso de refuerzo academico")
                .build();

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.isStudentEnrolled(eq(COURSE_ID), any())).thenReturn(true);
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.notifyAlert(alertId, request);

        // THEN
        assertNotNull(result);
        assertNotNull(alert.getNotifiedAt());
        assertNotNull(alert.getNotifiedBy());
        assertEquals(2, result.getDispatchedNoticesCount());
        InOrder organizationScopeOrder = inOrder(tenantContext, alertRepository);
        organizationScopeOrder.verify(tenantContext)
                .apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        organizationScopeOrder.verify(alertRepository).findById(alertId);
        verify(reportScopeResolver).resolve(COURSE_ID);
        verify(manualNoticeService, times(2)).notify(any(ManualNoticeRequestDto.class), any(String.class), any(String.class), any());
        verify(alertRepository).markNotified(eq(alertId), any(), any());
    }

    @Test
    @DisplayName("notifyAlert: without explicit student IDs resolves HIGH_RISK students from cohort summary")
    void notifyAlert_withoutExplicitStudentIds_resolvesHighRiskStudentsAndDispatches() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setDetails("25% of students in high risk");

        final UUID highRiskStudentId = UUID.randomUUID();
        final UUID lowRiskStudentId = UUID.randomUUID();
        final List<StudentActivitySummaryDto> summaries = List.of(
                StudentActivitySummaryDto.builder().studentId(highRiskStudentId.toString()).riskLevel(RiskLevel.RED).build(),
                StudentActivitySummaryDto.builder().studentId(lowRiskStudentId.toString()).riskLevel(RiskLevel.GREEN).build()
        );

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(summaries);
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        assertNotNull(result);
        assertEquals(1, result.getDispatchedNoticesCount());
        verify(manualNoticeService, times(1)).notify(any(ManualNoticeRequestDto.class), eq("alert-" + alertId + "-student-" + highRiskStudentId), any(String.class),
                any());
    }

    @Test
    @DisplayName("notifyAlert: FAILURE_RATE alert resolves students with failed challenges")
    void notifyAlert_failureRateAlert_resolvesStudentsWithFailuresAndDispatches() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.FAILURE_RATE);
        alert.setStatus(AlertStatus.ACTIVE);

        final UUID failedStudentId = UUID.randomUUID();
        final UUID passedStudentId = UUID.randomUUID();
        final List<StudentActivitySummaryDto> summaries = List.of(
                StudentActivitySummaryDto.builder().studentId(failedStudentId.toString()).challengesFailed(3).build(),
                StudentActivitySummaryDto.builder().studentId(passedStudentId.toString()).challengesFailed(0).build()
        );

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(summaries);
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        assertNotNull(result);
        assertEquals(1, result.getDispatchedNoticesCount());
        verify(manualNoticeService, times(1)).notify(any(ManualNoticeRequestDto.class), eq("alert-" + alertId + "-student-" + failedStudentId), any(String.class),
                any());
    }

    @Test
    @DisplayName("notifyAlert: no affected students found throws ResponseStatusException with BAD_REQUEST")
    void notifyAlert_noAffectedStudents_throwsBadRequestException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setStatus(AlertStatus.ACTIVE);

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("No affected students found"));
    }

    @Test
    @DisplayName("notifyAlert: students exist in cohort but none match indicator throws BAD_REQUEST")
    void notifyAlert_whenStudentsExistButNoneMatchIndicator_throwsBadRequestException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);
        alert.setStatus(AlertStatus.ACTIVE);

        final UUID greenStudentId = UUID.randomUUID();
        final List<StudentActivitySummaryDto> summaries = List.of(
                StudentActivitySummaryDto.builder()
                        .studentId(greenStudentId.toString())
                        .riskLevel(RiskLevel.GREEN)
                        .build()
        );

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(summaries);

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("No affected students found"));
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("notifyAlert: professor unauthorized for course throws AccessDeniedException")
    void notifyAlert_professorUnauthorizedCourse_throwsAccessDeniedException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId("UNAUTHORIZED-COURSE");
        alert.setStatus(AlertStatus.ACTIVE);

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        doThrow(new AccessDeniedException("Access denied: insufficient permissions"))
                .when(reportScopeResolver).resolve("UNAUTHORIZED-COURSE");

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        assertThrows(AccessDeniedException.class, action);
        verify(alertRepository, never()).markNotified(any(), any(), any());
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("notifyAlert: notice service exception bubbles up for transactional rollback")
    void notifyAlert_whenNoticeServiceFails_propagatesExceptionAndRollsBack() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setIndicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE);
        alert.setStatus(AlertStatus.ACTIVE);

        final UUID highRiskStudentId = UUID.randomUUID();
        final List<StudentActivitySummaryDto> summaries = List.of(
                StudentActivitySummaryDto.builder()
                        .studentId(highRiskStudentId.toString())
                        .riskLevel(RiskLevel.RED)
                        .build()
        );

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(summaries);
        doThrow(new RuntimeException("Kafka notice dispatch failure"))
                .when(manualNoticeService).notify(any(), any(), any(), any());

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, null);

        // THEN
        final RuntimeException ex = assertThrows(RuntimeException.class, action);
        assertEquals("Kafka notice dispatch failure", ex.getMessage());
    }

    @Test
    @DisplayName("notifyAlert: explicit student not enrolled in cohort throws BAD_REQUEST")
    void notifyAlert_studentNotEnrolledInCourse_throwsBadRequestException() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setStatus(AlertStatus.ACTIVE);

        final UUID outsideStudentId = UUID.randomUUID();
        final AlertNotificationRequestDto request = AlertNotificationRequestDto.builder()
                .studentIds(List.of(outsideStudentId))
                .build();

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.isStudentEnrolled(COURSE_ID, outsideStudentId.toString())).thenReturn(false);

        // WHEN
        final Executable action = () -> alertEvaluatorService.notifyAlert(alertId, request);

        // THEN
        final ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("is not enrolled in course"));
        verify(manualNoticeService, never()).notify(any(), any(), any(), any());
    }

    @Test
    @DisplayName("notifyAlert: reason longer than 450 characters is truncated cleanly")
    void notifyAlert_longReason_truncatedToMaxCharacters() {
        // GIVEN
        final UUID alertId = UUID.randomUUID();
        final Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setId(alertId);
        alert.setCourseId(COURSE_ID);
        alert.setStatus(AlertStatus.ACTIVE);

        final UUID studentId = UUID.randomUUID();
        final String longReason = "a".repeat(600);
        final AlertNotificationRequestDto request = AlertNotificationRequestDto.builder()
                .studentIds(List.of(studentId))
                .reason(longReason)
                .build();

        when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        when(alertRepository.markNotified(eq(alertId), any(), any())).thenReturn(1);
        when(cohortSummaryQuery.isStudentEnrolled(eq(COURSE_ID), any())).thenReturn(true);
        when(manualNoticeService.notify(any(), any(), any(), any()))
                .thenReturn(ManualNoticeResultDto.builder().noticeId(UUID.randomUUID()).build());

        // WHEN
        final AlertResponseDto result = alertEvaluatorService.notifyAlert(alertId, request);

        // THEN
        assertNotNull(result);
        verify(manualNoticeService).notify(
                argThat(req -> req.getReason().length() == 450),
                any(String.class),
                any(String.class),
                any()
        );
    }

    /** A failed persistence operation must never leave an administrative row. */
    @Test
    @DisplayName("Manual resolution persistence failure prevents audit")
    void resolveAlert_engineFailure_doesNotAudit() {
        // GIVEN
        Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.findById(alert.getId())).thenReturn(Optional.of(alert));
        IllegalStateException failure = new IllegalStateException("Alert storage unavailable");
        when(auditEngine.resolveManually(alert)).thenThrow(failure);
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> auditService.resolveAlert(alert.getId()));
        // THEN
        assertEquals(failure, thrown);
        verifyNoInteractions(alertAuditor, auditModelMapper);
    }

    /** Failing audit storage aborts the same transaction as resolution. */
    @Test
    @DisplayName("Manual resolution audit failure propagates without mapping a response")
    void resolveAlert_auditFailure_propagatesException() {
        // GIVEN
        Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setStatus(AlertStatus.ACTIVE);
        when(alertRepository.findById(alert.getId())).thenReturn(Optional.of(alert));
        when(auditEngine.resolveManually(alert)).thenAnswer(invocation -> {
            alert.setStatus(AlertStatus.RESOLVED);
            return alert;
        });
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(alertAuditor).resolved(alert, AlertStatus.ACTIVE);
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> auditService.resolveAlert(alert.getId()));
        // THEN
        assertEquals(failure, thrown);
        InOrder auditOrder = inOrder(auditEngine, alertAuditor);
        auditOrder.verify(auditEngine).resolveManually(alert);
        auditOrder.verify(alertAuditor).resolved(alert, AlertStatus.ACTIVE);
        verifyNoInteractions(auditModelMapper);
    }

    private static AlertThreshold buildThreshold(final UUID id, final AlertIndicator indicator,
                                                 final String courseId, final BigDecimal minValue,
                                                 final BigDecimal maxValue, final boolean enabled,
                                                 final OffsetDateTime createdAt,
                                                 final OffsetDateTime updatedAt) {
        AlertThreshold threshold = new AlertThreshold();
        threshold.setId(id);
        threshold.setIndicator(indicator);
        threshold.setCourseId(courseId);
        threshold.setMinValue(minValue);
        threshold.setMaxValue(maxValue);
        threshold.setEnabled(enabled);
        threshold.setCreatedAt(createdAt);
        threshold.setUpdatedAt(updatedAt);
        return threshold;
    }
}

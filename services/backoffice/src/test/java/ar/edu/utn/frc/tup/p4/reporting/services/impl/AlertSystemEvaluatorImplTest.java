package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertMetricCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * Unit tests for {@link AlertSystemEvaluatorImpl}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for AlertSystemEvaluatorImpl")
class AlertSystemEvaluatorImplTest {

    private static final String COURSE_ID = "CS-101";

    @Mock
    private AlertThresholdRepository alertThresholdRepository;

    @Mock
    private CourseOrganizationRepository courseOrganizationRepository;

    @Mock
    private AlertMetricCalculator alertMetricCalculator;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private AlertEvaluationEngine alertEvaluationEngine;

    @Mock
    private MinimumSampleProvider minimumSampleProvider;

    private ModelMapper modelMapper;

    private AlertSystemEvaluatorImpl systemEvaluator;

    @BeforeEach
    void setUp() {
        modelMapper = new ModelMapper();
        lenient().when(courseOrganizationRepository.findById(anyString())).thenAnswer(invocation -> {
            CourseOrganization course = new CourseOrganization();
            course.setCourseId(invocation.getArgument(0));
            course.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
            return Optional.of(course);
        });
        systemEvaluator = new AlertSystemEvaluatorImpl(
                alertThresholdRepository,
                courseOrganizationRepository,
                alertMetricCalculator,
                tenantContext,
                transactionManager,
                modelMapper,
                alertEvaluationEngine,
                minimumSampleProvider
        );
    }

    @Test
    @DisplayName("evaluateAll: empty enabled thresholds returns empty list")
    void evaluateAll_emptyThresholds_returnsEmptyList() {
        // GIVEN
        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of());

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
        verify(tenantContext).applySystemScope();
    }

    @Test
    @DisplayName("evaluateOrganization: empty thresholds reads only the requested organization")
    void evaluateOrganization_emptyThresholds_usesOrganizationScope() {
        // GIVEN
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-000000000002");
        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(List.of());
        when(alertMetricCalculator.getAvailableCourses()).thenReturn(List.of());

        // WHEN
        List<AlertResponseDto> result = systemEvaluator.evaluateOrganization(organizationId);

        // THEN
        assertTrue(result.isEmpty());
        verify(tenantContext).apply(ReportScope.forOrganization(organizationId));
        verify(tenantContext, never()).applySystemScope();
    }

    @Test
    @DisplayName("evaluateAll: evaluates course and global thresholds in isolated transactions")
    void evaluateAll_evaluatesAllThresholds() {
        // GIVEN
        final AlertThreshold threshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        final AlertThreshold globalThreshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(30), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(threshold, globalThreshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(alertMetricCalculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID, 5))
                .thenReturn(BigDecimal.valueOf(25));
        when(alertMetricCalculator.getAvailableCourses()).thenReturn(List.of(COURSE_ID));
        when(alertMetricCalculator.computeMetric(AlertIndicator.FAILURE_RATE, COURSE_ID, 5))
                .thenReturn(BigDecimal.valueOf(35));

        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setThreshold(threshold);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCurrentValue(BigDecimal.valueOf(25));

        when(alertEvaluationEngine.evaluate(any(), eq(COURSE_ID), any()))
                .thenReturn(Optional.of(alert));

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertEquals(2, result.size());
        verify(tenantContext).applySystemScope();
        verify(tenantContext, times(4)).apply(ReportScope.forCourse(
                COURSE_ID, TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("evaluateAll: null metric value skips evaluation engine")
    void evaluateAll_nullMetricValue_skipsEngine() {
        // GIVEN
        final AlertThreshold threshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.CSAT_SATISFACTION, COURSE_ID,
                BigDecimal.valueOf(70), null, true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(threshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(alertMetricCalculator.computeMetric(AlertIndicator.CSAT_SATISFACTION, COURSE_ID, 5))
                .thenReturn(null);

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("evaluateAll: failure in one pair continues evaluating other pairs")
    void evaluateAll_failureInOnePair_continuesEvaluatingOtherPairs() {
        // GIVEN: Two thresholds, first one throws exception during metric calculation
        final AlertThreshold failingThreshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        final AlertThreshold succeedingThreshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, "CURS-SUCCESS-2",
                null, BigDecimal.valueOf(30), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(failingThreshold, succeedingThreshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);

        when(alertMetricCalculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID, 5))
                .thenThrow(new RuntimeException("Transient metric error"));
        when(alertMetricCalculator.computeMetric(AlertIndicator.FAILURE_RATE, "CURS-SUCCESS-2", 5))
                .thenReturn(BigDecimal.valueOf(35));

        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setThreshold(succeedingThreshold);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCurrentValue(BigDecimal.valueOf(35));

        when(alertEvaluationEngine.evaluate(eq(succeedingThreshold), eq("CURS-SUCCESS-2"), eq(BigDecimal.valueOf(35))))
                .thenReturn(Optional.of(alert));

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN: One alert generated from the succeeding pair
        assertNotNull(result);
        assertEquals(1, result.size());
    }

    @Test
    @DisplayName("evaluateAll: null thresholds returns empty list")
    void evaluateAll_nullThresholds_returnsEmptyList() {
        // GIVEN
        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull()).thenReturn(null);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("evaluateAll: global threshold with null available courses returns empty list")
    void evaluateAll_globalThresholdNullAvailableCourses_returnsEmptyList() {
        // GIVEN
        final AlertThreshold globalThreshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(30), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(globalThreshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(alertMetricCalculator.getAvailableCourses()).thenReturn(null);

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("evaluateAll: alert without threshold maps response without threshold id")
    void evaluateAll_alertWithoutThreshold_mapsWithoutThresholdId() {
        // GIVEN
        final AlertThreshold threshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID,
                null, BigDecimal.valueOf(20), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));

        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(threshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(alertMetricCalculator.computeMetric(AlertIndicator.HIGH_RISK_STUDENTS_RATE, COURSE_ID, 5))
                .thenReturn(BigDecimal.valueOf(25));

        final Alert alert = new Alert();
        alert.setId(UUID.randomUUID());
        alert.setThreshold(null);
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setCurrentValue(BigDecimal.valueOf(25));
        when(alertEvaluationEngine.evaluate(any(), eq(COURSE_ID), any()))
                .thenReturn(Optional.of(alert));

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertEquals(1, result.size());
        assertNull(result.get(0).getThresholdId());
    }

    @Test
    @DisplayName("evaluateAll: global threshold with empty available courses returns empty list")
    void evaluateAll_globalThresholdEmptyAvailableCourses_returnsEmptyList() {
        // GIVEN
        final AlertThreshold globalThreshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(30), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(globalThreshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(alertMetricCalculator.getAvailableCourses()).thenReturn(List.of());

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("evaluateAll: global threshold evaluates every available course")
    void evaluateAll_globalThresholdMultipleCourses_evaluatesEachCourse() {
        // GIVEN
        final AlertThreshold globalThreshold = buildThreshold(
                UUID.randomUUID(), AlertIndicator.FAILURE_RATE, null,
                null, BigDecimal.valueOf(30), true,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
        when(alertThresholdRepository.findByEnabledTrueAndDeletedAtIsNull())
                .thenReturn(List.of(globalThreshold));
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(alertMetricCalculator.getAvailableCourses()).thenReturn(List.of("C-A", "C-B"));
        when(alertMetricCalculator.computeMetric(AlertIndicator.FAILURE_RATE, "C-A", 5))
                .thenReturn(BigDecimal.valueOf(35));
        when(alertMetricCalculator.computeMetric(AlertIndicator.FAILURE_RATE, "C-B", 5))
                .thenReturn(BigDecimal.valueOf(40));

        final Alert alertA = new Alert();
        alertA.setId(UUID.randomUUID());
        alertA.setThreshold(globalThreshold);
        alertA.setStatus(AlertStatus.ACTIVE);
        final Alert alertB = new Alert();
        alertB.setId(UUID.randomUUID());
        alertB.setThreshold(globalThreshold);
        alertB.setStatus(AlertStatus.ACTIVE);
        when(alertEvaluationEngine.evaluate(globalThreshold, "C-A", BigDecimal.valueOf(35)))
                .thenReturn(Optional.of(alertA));
        when(alertEvaluationEngine.evaluate(globalThreshold, "C-B", BigDecimal.valueOf(40)))
                .thenReturn(Optional.of(alertB));

        final TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);

        // WHEN
        final List<AlertResponseDto> result = systemEvaluator.evaluateAll();

        // THEN
        assertNotNull(result);
        assertEquals(2, result.size());
        verify(tenantContext, times(2)).apply(ReportScope.forCourse("C-A", TestOrganizations.ORGANIZATION_ID));
        verify(tenantContext, times(2)).apply(ReportScope.forCourse("C-B", TestOrganizations.ORGANIZATION_ID));
    }

    private static AlertThreshold buildThreshold(final UUID id, final AlertIndicator indicator,
                                                 final String courseId, final BigDecimal minValue,
                                                 final BigDecimal maxValue, final boolean enabled,
                                                 final OffsetDateTime createdAt,
                                                 final OffsetDateTime updatedAt) {
        AlertThreshold threshold = new AlertThreshold();
        threshold.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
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

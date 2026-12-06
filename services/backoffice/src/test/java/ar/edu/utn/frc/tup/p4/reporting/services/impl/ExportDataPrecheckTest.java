package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ExecutableMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for ExportDataPrecheck")
class ExportDataPrecheckTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final String COURSE_ID = "CS-101";
    private static final int MINIMUM_SAMPLE = 7;

    @Mock
    private ReportDatasetFormatter datasetFormatter;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private MinimumSampleProvider minimumSampleProvider;

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ParameterAuditRows parameterAuditRows;

    @Mock
    private ExecutableMetrics executableMetrics;

    private ExportDataPrecheck precheck;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactionManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
            }
        };
        precheck = new ExportDataPrecheck(datasetFormatter, tenantContext, transactionManager, minimumSampleProvider,
                cohortSummaryQuery, parameterAuditRows, executableMetrics);
    }

    @Test
    @DisplayName("requireData lets a report with rows go on")
    void requireData_courseReportWithRows_doesNotThrow() {
        // GIVEN
        when(cohortSummaryQuery.hasCohortSummary(COURSE_ID, false)).thenReturn(true);

        // WHEN / THEN
        assertDoesNotThrow(() -> precheck.requireData(ExportType.COHORT_SUMMARY, COURSE_ID, ORGANIZATION_ID, null,
                null));
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_ID, ORGANIZATION_ID));
        verify(datasetFormatter, never()).getRows(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("requireData refuses a report with no rows with BACKOFFICE_EXPORT_NO_DATA (422)")
    void requireData_courseReportWithoutRows_throwsNoData() {
        // GIVEN
        when(cohortSummaryQuery.hasCohortSummary(COURSE_ID, true)).thenReturn(false);

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.STUDENTS_AT_RISK, COURSE_ID, ORGANIZATION_ID, null, null));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, thrown.getErrorCode());
        assertEquals(ExportDataPrecheck.NO_DATA_MESSAGE, thrown.getMessage());
        assertTrue(thrown.getParams().isEmpty());
    }

    @Test
    @DisplayName("requireData reads a platform report under the organization scope")
    void requireData_reportWithoutCourse_readsUnderTheOrganizationScope() {
        // GIVEN
        when(parameterAuditRows.hasRows(any(), eq(ORGANIZATION_ID))).thenReturn(true);

        // WHEN
        precheck.requireData(ExportType.PARAMETERS_AUDIT, null, ORGANIZATION_ID, null, null);

        // THEN
        verify(tenantContext).apply(ReportScope.forOrganization(ORGANIZATION_ID));
        verify(minimumSampleProvider, never()).getMinimumSample(any(UUID.class));
    }

    @Test
    @DisplayName("requireData refuses a dynamic report whose table has no rows, using PAR-18 of the organization")
    void requireData_dynamicReportWithoutRows_throwsNoData() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId(COURSE_ID).build();
        when(minimumSampleProvider.getMinimumSample(ORGANIZATION_ID)).thenReturn(MINIMUM_SAMPLE);
        when(datasetFormatter.getDynamicTable(eq(definition), any(ReportScope.class), eq(MINIMUM_SAMPLE)))
                .thenReturn(ExportTable.of(List.of("Período"), List.of()));

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.DYNAMIC_METRICS, COURSE_ID, ORGANIZATION_ID, null, definition));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, thrown.getErrorCode());
    }

    @Test
    @DisplayName("requireData names the metrics that cannot be computed and PAR-18 when a dynamic report is empty")
    void requireData_dynamicReportWithUnavailableMetric_namesItInTheParams() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId(COURSE_ID)
                .metrics(List.of(ReportMetric.APPROVAL_RATE, ReportMetric.AI_TUTOR_USAGE)).build();
        when(minimumSampleProvider.getMinimumSample(ORGANIZATION_ID)).thenReturn(MINIMUM_SAMPLE);
        when(executableMetrics.of(definition.getMetrics())).thenReturn(List.of(ReportMetric.APPROVAL_RATE));
        when(datasetFormatter.getDynamicTable(eq(definition), any(ReportScope.class), eq(MINIMUM_SAMPLE)))
                .thenReturn(ExportTable.of(List.of("Período"), List.of()));

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.DYNAMIC_METRICS, COURSE_ID, ORGANIZATION_ID, null, definition));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, thrown.getErrorCode());
        assertEquals(List.of("AI_TUTOR_USAGE"), thrown.getParams().get(ExportDataPrecheck.UNAVAILABLE_METRICS_PARAM));
        assertEquals(MINIMUM_SAMPLE, thrown.getParams().get(ExportDataPrecheck.MINIMUM_SAMPLE_PARAM));
    }

    @Test
    @DisplayName("requireData names an unavailable metric once, however many times the definition repeats it")
    void requireData_dynamicReportWithRepeatedUnavailableMetric_namesItOnce() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId(COURSE_ID)
                .metrics(List.of(ReportMetric.AI_TUTOR_USAGE, ReportMetric.AI_TUTOR_USAGE)).build();
        when(minimumSampleProvider.getMinimumSample(ORGANIZATION_ID)).thenReturn(MINIMUM_SAMPLE);
        when(executableMetrics.of(definition.getMetrics())).thenReturn(List.of());
        when(datasetFormatter.getDynamicTable(eq(definition), any(ReportScope.class), eq(MINIMUM_SAMPLE)))
                .thenReturn(ExportTable.of(List.of("Período"), List.of()));

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.DYNAMIC_METRICS, COURSE_ID, ORGANIZATION_ID, null, definition));

        // THEN
        assertEquals(List.of("AI_TUTOR_USAGE"), thrown.getParams().get(ExportDataPrecheck.UNAVAILABLE_METRICS_PARAM));
    }

    @Test
    @DisplayName("requireData leaves the unavailable metrics out of the params when every metric can be computed")
    void requireData_dynamicReportWithOnlyComputableMetrics_givesOnlyTheMinimumSample() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId(COURSE_ID)
                .metrics(List.of(ReportMetric.CSAT_SATISFIED_PCT)).build();
        when(minimumSampleProvider.getMinimumSample(ORGANIZATION_ID)).thenReturn(MINIMUM_SAMPLE);
        when(executableMetrics.of(definition.getMetrics())).thenReturn(List.of(ReportMetric.CSAT_SATISFIED_PCT));
        when(datasetFormatter.getDynamicTable(eq(definition), any(ReportScope.class), eq(MINIMUM_SAMPLE)))
                .thenReturn(ExportTable.of(List.of("Período"), List.of()));

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.DYNAMIC_METRICS, COURSE_ID, ORGANIZATION_ID, null, definition));

        // THEN
        assertEquals(Map.of(ExportDataPrecheck.MINIMUM_SAMPLE_PARAM, MINIMUM_SAMPLE), thrown.getParams());
    }

    @Test
    @DisplayName("requireData lets a dynamic report with rows go on")
    void requireData_dynamicReportWithRows_doesNotThrow() {
        // GIVEN
        ReportConfigDto definition = ReportConfigDto.builder().courseId(COURSE_ID).build();
        when(minimumSampleProvider.getMinimumSample(ORGANIZATION_ID)).thenReturn(MINIMUM_SAMPLE);
        when(datasetFormatter.getDynamicTable(eq(definition), any(ReportScope.class), eq(MINIMUM_SAMPLE)))
                .thenReturn(ExportTable.of(List.of("Período"), List.of(List.of("2026-10"))));

        // WHEN / THEN
        assertDoesNotThrow(() -> precheck.requireData(ExportType.DYNAMIC_METRICS, COURSE_ID, ORGANIZATION_ID, null,
                definition));
    }

    @Test
    @DisplayName("requireData refuses a cohort report without course, with no query")
    void requireData_cohortReportWithoutCourse_throwsNoData() {
        // GIVEN / WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.COHORT_SUMMARY, null, ORGANIZATION_ID, null, null));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, thrown.getErrorCode());
        verifyNoInteractions(cohortSummaryQuery);
    }

    @Test
    @DisplayName("requireData refuses an audit with no change, asking the history for one")
    void requireData_auditWithoutChanges_throwsNoData() {
        // GIVEN
        when(parameterAuditRows.hasRows(any(), eq(ORGANIZATION_ID))).thenReturn(false);

        // WHEN / THEN
        assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.PARAMETERS_AUDIT, null, ORGANIZATION_ID, null, null));
        verify(datasetFormatter, never()).getRows(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("requireData lets the AI report fail as its job would, instead of calling it empty")
    void requireData_aiReport_propagatesTheFailure() {
        // GIVEN
        when(datasetFormatter.getRows(eq(ExportType.AI_CONSUMPTION_METRICS), any(), any(), any(), any()))
                .thenThrow(new UnsupportedOperationException("not available"));

        // WHEN / THEN
        assertThrows(UnsupportedOperationException.class, () -> precheck.requireData(
                ExportType.AI_CONSUMPTION_METRICS, null, ORGANIZATION_ID, null, null));
    }
    /** New predicates must reach the same existence query used by export rows. */
    @Test
    @DisplayName("Audit precheck forwards entity, course and text filters without loading rows")
    void requireData_auditWithNewFilters_delegatesExistence() {
        // GIVEN
        AuditHistoryFilter filter = AuditHistoryFilter.of(AuditQueryDto.builder()
                .entityType(List.of("GLOBAL_PARAMETER")).eventType(List.of("PARAMETER_DELETED"))
                .courseId(ORGANIZATION_ID).q("PAR-12").build());
        when(parameterAuditRows.hasRows(filter, ORGANIZATION_ID)).thenReturn(true);
        // WHEN
        precheck.requireData(ExportType.PARAMETERS_AUDIT, null, ORGANIZATION_ID, filter, null);
        // THEN
        verify(parameterAuditRows).hasRows(filter, ORGANIZATION_ID);
        verify(parameterAuditRows).exceedsLimit(filter, ORGANIZATION_ID);
        verify(datasetFormatter, never()).getRows(any(), any(), any(), any(), any());
    }

    /** Audit exports over MAX_AUDIT_ROWS fail in precheck instead of queueing a doomed async job. */
    @Test
    @DisplayName("requireData refuses PARAMETERS_AUDIT exceeding MAX_AUDIT_ROWS with BACKOFFICE_REPORT_TOO_LARGE")
    void requireData_auditBeyondMaxRows_throwsTooLarge() {
        // GIVEN
        AuditHistoryFilter filter = AuditHistoryFilter.NONE;
        when(parameterAuditRows.hasRows(filter, ORGANIZATION_ID)).thenReturn(true);
        when(parameterAuditRows.exceedsLimit(filter, ORGANIZATION_ID)).thenReturn(true);

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> precheck.requireData(ExportType.PARAMETERS_AUDIT, null, ORGANIZATION_ID, filter, null));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_REPORT_TOO_LARGE, thrown.getErrorCode());
        assertEquals(Map.of("limit", ParameterAuditRows.MAX_AUDIT_ROWS), thrown.getParams());
        verify(datasetFormatter, never()).getRows(any(), any(), any(), any(), any());
    }
}

package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ExecutableMetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tells, before an export job exists, whether the report has any row.
 * A report with none is refused with 422 BACKOFFICE_EXPORT_NO_DATA, so the
 * person reads why at once instead of downloading an empty file. It reads
 * with the scope the job will use, in its own read-only transaction, and
 * asks for one row, not the whole report, where the type allows it.
 */
@Component
@RequiredArgsConstructor
public class ExportDataPrecheck {

    /** Why a report is refused: nothing to export. */
    static final String NO_DATA_MESSAGE =
            "There is no data to export for this report";

    /** Why a bounded audit export is refused before creating a job. */
    private static final String TOO_LARGE_MESSAGE_TEMPLATE =
            "The audit export covers more than %d entries; narrow its filters or period";

    /** Precheck outcome indicating data is present within export limits. */
    private static final int OUTCOME_OK = 0;

    /** Precheck outcome indicating no matching rows exist. */
    private static final int OUTCOME_EMPTY = 1;

    /** Outcome when audit rows exceed {@link ParameterAuditRows#MAX_AUDIT_ROWS}. */
    private static final int OUTCOME_TOO_LARGE = 2;

    /** Param naming the requested metrics that cannot be computed today. */
    static final String UNAVAILABLE_METRICS_PARAM = "unavailable_metrics";

    /** Param with the minimum number of people (PAR-18) the aggregated metrics need. */
    static final String MINIMUM_SAMPLE_PARAM = "minimum_sample";

    /** Formats the rows of each report type. */
    private final ReportDatasetFormatter datasetFormatter;

    /** Applies the row level security scope of the read. */
    private final TenantContext tenantContext;

    /** Platform transaction manager for the read. */
    private final PlatformTransactionManager transactionManager;

    /** Minimum sample (PAR-18) of the dynamic reports. */
    private final MinimumSampleProvider minimumSampleProvider;

    /** Tells whether a course has student summaries. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /** Tells whether the parameter history has changes. */
    private final ParameterAuditRows parameterAuditRows;

    /** Tells which metrics of a dynamic report can be computed today. */
    private final ExecutableMetrics executableMetrics;

    /**
     * Refuses a report that has no rows.
     * @param type export type
     * @param courseId course of the report, or null for the platform
     * @param organizationId organization of the request
     * @param auditFilter filters of a PARAMETERS_AUDIT export, or null
     * @param definition definition of a DYNAMIC_METRICS export, or null
     */
    public void requireData(final ExportType type, final String courseId,
                            final UUID organizationId,
                            final AuditHistoryFilter auditFilter,
                            final ReportConfigDto definition) {
        // PAR-18 is in the administration schema, which the RLS role of
        // the read below cannot read: it is asked first, outside of it.
        final int minimumSample = type == ExportType.DYNAMIC_METRICS
                ? minimumSampleProvider.getMinimumSample(organizationId) : 0;
        final ReportScope scope = courseId != null
                ? ReportScope.forCourse(courseId, organizationId)
                : ReportScope.forOrganization(organizationId);
        final TransactionTemplate readTx =
                new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        readTx.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        final Integer outcome = readTx.execute(status -> {
            tenantContext.apply(scope);
            if (type == ExportType.DYNAMIC_METRICS) {
                return datasetFormatter.getDynamicTable(definition, scope, minimumSample)
                        .rows().isEmpty() ? OUTCOME_EMPTY : OUTCOME_OK;
            }
            if (!hasRows(type, courseId, auditFilter, organizationId)) {
                return OUTCOME_EMPTY;
            }
            if (type == ExportType.PARAMETERS_AUDIT
                    && parameterAuditRows.exceedsLimit(auditFilter, organizationId)) {
                return OUTCOME_TOO_LARGE;
            }
            return OUTCOME_OK;
        });
        throwIfRejected(outcome, type, definition, minimumSample);
    }

    /** Throws typed violation when precheck fails.
     * @param outcome evaluated code
     * @param type export type
     * @param definition optional config
     * @param minimumSample PAR-18 value */
    private void throwIfRejected(final Integer outcome,
                                 final ExportType type,
                                 final ReportConfigDto definition,
                                 final int minimumSample) {
        if (outcome == null || outcome == OUTCOME_OK) {
            return;
        }
        if (outcome == OUTCOME_EMPTY) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA,
                    noDataParams(type, definition, minimumSample),
                    NO_DATA_MESSAGE);
        }
        if (outcome == OUTCOME_TOO_LARGE) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_REPORT_TOO_LARGE,
                    Map.of("limit", ParameterAuditRows.MAX_AUDIT_ROWS),
                    TOO_LARGE_MESSAGE_TEMPLATE.formatted(ParameterAuditRows.MAX_AUDIT_ROWS));
        }
    }

    // Only a dynamic report has something to say: the metrics the engine
    // cannot compute today (they are dropped from the file) and PAR-18, which
    // the aggregated ones need. Nothing about the data itself leaves here.
    private Map<String, Object> noDataParams(final ExportType type,
                                             final ReportConfigDto definition,
                                             final int minimumSample) {
        if (type != ExportType.DYNAMIC_METRICS || definition == null) {
            return Map.of();
        }
        final List<ReportMetric> requested = definition.getMetrics() == null
                ? List.of() : definition.getMetrics();
        final List<ReportMetric> executable = executableMetrics.of(requested);
        final List<String> unavailable = requested.stream()
                .filter(metric -> metric != null && !executable.contains(metric))
                .map(ReportMetric::name)
                .distinct()
                .toList();
        final Map<String, Object> params = new LinkedHashMap<>();
        if (!unavailable.isEmpty()) {
            params.put(UNAVAILABLE_METRICS_PARAM, unavailable);
        }
        params.put(MINIMUM_SAMPLE_PARAM, minimumSample);
        return params;
    }

    // The student reports and the audit ask the database for one row.
    // Any other type reads its rows, as the job will (AI reports fail).
    private boolean hasRows(final ExportType type, final String courseId,
                            final AuditHistoryFilter auditFilter,
                            final UUID organizationId) {
        if (type == null) {
            return false;
        }
        return switch (type) {
            case COHORT_SUMMARY, TEACHER_PANEL -> courseId != null
                    && cohortSummaryQuery.hasCohortSummary(courseId, false);
            case STUDENTS_AT_RISK -> courseId != null
                    && cohortSummaryQuery.hasCohortSummary(courseId, true);
            case PARAMETERS_AUDIT ->
                    parameterAuditRows.hasRows(auditFilter, organizationId);
            default -> !datasetFormatter.getRows(type, courseId,
                    OffsetDateTime.now(ZoneOffset.UTC), auditFilter,
                    organizationId).isEmpty();
        };
    }
}

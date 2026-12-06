package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.ReadModelFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportMetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportRunService;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportTemplateLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.MetricRules;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportDefinitionValidator;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportScopeGuard;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ScopedReportRunner;
import ar.edu.utn.frc.tup.p4.reporting.services.practice.PracticeSnapshotFreshness;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

// Not transactional on purpose: the definition is judged before a
// connection is taken, only the runner opens the read-only transaction and
// the freshness is asked after it (a missing PAR must not roll it back).
/**
 * Runs a dynamic report (US-15): resolves its definition, validates it,
 * executes what the engine can compute and pages the result.
 */
@Service
@RequiredArgsConstructor
public class ReportRunServiceImpl implements ReportRunService {

    /** Checks the definition against the allow-list (400). */
    private final ReportDefinitionValidator validator;

    /** Fills and limits the period of the report (400 and 422). */
    private final ReportPeriodResolver periodResolver;

    /** Authorizes the report before its read transaction; identifies owners. */
    private final ReportScopeGuard scopeGuard;

    /** Applies the already authorized scope and reads inside one transaction. */
    private final ScopedReportRunner runner;

    /** Freshness of the read model the activity metrics read (HU10). */
    private final ReadModelFreshnessProvider readModelFreshnessProvider;

    /** Ingestion freshness, for a run that did not read the read model. */
    private final DataFreshnessProvider ingestionFreshnessProvider;

    /** Template store (15-T3). */
    private final ReportTemplateLookup templateLookup;

    /** Metric catalog (15-T1). */
    private final ReportMetricAvailability availability;

    /** Minimum people a survey needs to show its values (PAR-18). */
    private final MinimumSampleProvider minimumSampleProvider;

    /** Dates the practice counts by their last refresh, not by the events of T05. */
    private final PracticeSnapshotFreshness practiceFreshness;

    /**
     * Definition ready to run.
     *
     * @param config normalized definition that passed every rule
     * @param period period resolved against defaults and limits
     */
    private record Definition(ReportConfigDto config, ReportPlan.Period period) {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ReportRunResponseDto run(ReportRunRequestDto request) {
        Definition definition = definitionOf(request);
        ReportConfigDto config = definition.config();
        // Executable only when the engine can compute it and the catalog
        // offers it; the catalog, asked once, never enables a metric alone.
        Set<ReportMetric> offered = availability.availableMetrics();
        List<ReportMetric> executable = config.getMetrics().stream()
                .filter(metric -> MetricRules.ruleOf(metric).executable() && offered.contains(metric)).toList();
        List<ReportMetric> unavailable = config.getMetrics().stream()
                .filter(metric -> !executable.contains(metric)).toList();
        ReportPlan plan = new ReportPlan(executable, config.getGroupBy(), config.getRiskLevels(),
                definition.period());
        // Always called, even with nothing to execute: the 403 comes first.
        ReportScope scope = scopeGuard.resolve(config.getCourseId());
        // A sort or filter on a key out of the report fails before the run.
        ReportResultQuery selection = ReportResultQuery.of(request, config.getMetrics(), config.getGroupBy());
        int minimumSample = minimumSampleOf(executable);
        List<ReportRowDto> computed = runner.run(plan, scope, minimumSample);
        List<ReportRowDto> rows = selection.select(computed);
        DataFreshnessDto freshness = freshnessOf(executable, config.getMetrics(), scope);
        return ReportRunResponseDto.builder()
                .metrics(executable)
                .groupBy(config.getGroupBy())
                .rows(pageOf(rows, request.getPage(), request.getSize()))
                .unavailableMetrics(unavailable)
                .page(request.getPage())
                .size(request.getSize())
                .totalElements(rows.size())
                .unfilteredElements(computed.size())
                .freshness(freshness)
                .build();
    }

    // PAR-18 lives in the administration schema, so it is read here, before
    // the runner opens the scoped transaction, and only when a survey or
    // an academic outcome metric runs.
    private int minimumSampleOf(List<ReportMetric> executable) {
        boolean readsCohortCounts = executable.stream().anyMatch(metric -> {
            MetricRules.Family family = MetricRules.ruleOf(metric).family();
            return family == MetricRules.Family.SURVEY || family == MetricRules.Family.ACADEMIC_OUTCOME;
        });
        return readsCohortCounts ? minimumSampleProvider.getMinimumSample() : 0;
    }

    // The request rule is checked again: the service may be called directly.
    private Definition definitionOf(ReportRunRequestDto request) {
        Long templateId = request.getTemplateId();
        ReportConfigDto inline = request.getConfig();
        if ((templateId == null) == (inline == null)) {
            throw new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_SOURCE_AMBIGUOUS,
                    Map.of("fields", List.of("templateId", "config")),
                    "Exactly one of templateId or config is required");
        }
        if (inline != null) {
            return validated(inline);
        }
        ReportConfigDto saved = savedConfigOf(templateId);
        try {
            return validated(saved);
        } catch (InvalidReportDefinitionException invalid) {
            // The caller sent a valid request; what broke is the stored state.
            throw new BackofficeException(HttpStatus.UNPROCESSABLE_CONTENT,
                    BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_STALE,
                    Map.of("templateId", templateId),
                    "The saved template is no longer a valid report: " + invalid.getReason(), invalid);
        }
    }

    private Definition validated(ReportConfigDto config) {
        ReportConfigDto normalized = validator.validate(config);
        return new Definition(normalized, periodResolver.resolve(normalized.getFrom(), normalized.getTo()));
    }

    // A missing template and one of another owner answer the same 404.
    private ReportConfigDto savedConfigOf(long templateId) {
        return templateLookup.findOwnedConfig(templateId, scopeGuard.callerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_NOT_FOUND,
                        Map.of("templateId", templateId),
                        "Report template %d was not found".formatted(templateId)));
    }

    // An activity metric reads its population and risk from the read model,
    // so a projector that fell behind must show: the read model freshness
    // applies. A run that executed nothing did not read it and answers the
    // ingestion freshness of the themes it asked for. The assignments metrics
    // are neither: they read the counts stored by the REST refresh of T05, so
    // the events of T05 (which may keep arriving while the refresh fails, or
    // be off while it works) say nothing about them. Their freshness is the
    // instant of that refresh, in the scope of the course asked for, and it is
    // put next to the freshness of whatever else the report read.
    private DataFreshnessDto freshnessOf(List<ReportMetric> executable, List<ReportMetric> requested,
                                         ReportScope scope) {
        List<ReportMetric> others = executable.stream().filter(metric -> !readsPracticeSnapshot(metric)).toList();
        if (others.size() == executable.size()) {
            return eventsFreshnessOf(executable, requested);
        }
        DataFreshnessDto othersFreshness = others.isEmpty() ? null : eventsFreshnessOf(others, others);
        return practiceFreshness.freshnessOf(othersFreshness, runner.practiceSnapshotSyncOf(scope).orElse(null));
    }

    private DataFreshnessDto eventsFreshnessOf(List<ReportMetric> executable, List<ReportMetric> requested) {
        boolean readsTheReadModel = executable.stream()
                .anyMatch(metric -> MetricRules.ruleOf(metric).family() == MetricRules.Family.ACTIVITY);
        if (readsTheReadModel) {
            return readModelFreshnessProvider.freshness();
        }
        return ingestionFreshnessProvider.freshnessOf(sourceTeamsOf(executable.isEmpty() ? requested : executable));
    }

    private static boolean readsPracticeSnapshot(ReportMetric metric) {
        return MetricRules.ruleOf(metric).family() == MetricRules.Family.ASSIGNMENTS;
    }

    private static List<String> sourceTeamsOf(List<ReportMetric> metrics) {
        return metrics.stream().map(metric -> MetricRules.ruleOf(metric).sourceTeam()).distinct().toList();
    }

    // A page past the end is empty; the total still tells the real size.
    private static List<ReportRowDto> pageOf(List<ReportRowDto> rows, int page, int size) {
        long first = (long) page * size;
        if (first >= rows.size()) {
            return List.of();
        }
        long last = Math.min(first + size, rows.size());
        return List.copyOf(rows.subList((int) first, (int) last));
    }
}

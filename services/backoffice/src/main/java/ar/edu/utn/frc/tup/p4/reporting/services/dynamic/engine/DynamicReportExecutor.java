package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

// Shared by the run of a report and by the export job, which has no caller:
// both hand over the scope already applied to their transaction.
/**
 * Executes a dynamic report plan with the strategy of each metric family
 * (US-15) and puts their rows together: the activity metrics and the survey
 * metrics of one report come out in the same rows, joined by their group.
 */
@Service
@RequiredArgsConstructor
public class DynamicReportExecutor {

    /** Strategy of the activity family. */
    private final ActivityQueryStrategy activityStrategy;

    /** Strategy of the survey family. */
    private final SurveyQueryStrategy surveyStrategy;

    /** Strategy of the academic outcome family (promotion and dropout). */
    private final AcademicOutcomeQueryStrategy outcomeStrategy;

    /** Strategy of the assignments family (late submissions). */
    private final AssignmentsQueryStrategy assignmentsStrategy;

    /** Null-safe comparator for dimension string values. */
    private static final Comparator<String> NULL_SAFE_DIMENSION_COMPARATOR =
            Comparator.nullsFirst(Comparator.naturalOrder());

    /**
     * Runs every executable metric of the plan in the transaction of its scope.
     *
     * @param plan validated plan with the executable metrics
     * @param scope data the caller may read, already resolved
     * @param minimumSample minimum people to show a survey or an outcome
     * @return the rows of the report, ordered by its dimensions
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReportRowDto> execute(ReportPlan plan, ReportScope scope, int minimumSample) {
        List<ReportRowDto> activityRows = activityStrategy.execute(plan, scope);
        boolean runsSurveys = SurveyQueryStrategy.runsAny(plan);
        boolean runsOutcomes = AcademicOutcomeQueryStrategy.runsAny(plan);
        boolean runsAssignments = AssignmentsQueryStrategy.runsAny(plan);
        if (!runsSurveys && !runsOutcomes && !runsAssignments) {
            return activityRows;
        }
        List<ReportRowDto> surveyRows = runsSurveys ? surveyStrategy.execute(plan, scope, minimumSample) : List.of();
        List<ReportRowDto> outcomeRows =
                runsOutcomes ? outcomeStrategy.execute(plan, scope, minimumSample) : List.of();
        List<ReportRowDto> assignmentRows = runsAssignments ? assignmentsStrategy.execute(plan, scope) : List.of();
        return join(plan, activityRows, surveyRows, outcomeRows, assignmentRows);
    }

    // A survey, an outcome or an assignments metric is only grouped by
    // course, so a group is a course or the whole scope. A group one family
    // does not have keeps its cells empty: a cell per metric of the plan, always.
    private static List<ReportRowDto> join(ReportPlan plan, List<ReportRowDto> activityRows,
                                           List<ReportRowDto> surveyRows, List<ReportRowDto> outcomeRows,
                                           List<ReportRowDto> assignmentRows) {
        Map<Map<ReportDimension, String>, Map<ReportMetric, BigDecimal>> groups = new HashMap<>();
        Stream.of(activityRows, surveyRows, outcomeRows, assignmentRows).flatMap(List::stream).forEach(row ->
                groups.computeIfAbsent(row.getDimensions(), key -> new HashMap<>()).putAll(row.getValues()));
        return groups.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(groupOrder(plan.groupBy())))
                .map(group -> rowOf(plan, group.getKey(), group.getValue()))
                .toList();
    }

    // The order of the dimensions of the plan, text by text: courses and weeks
    // sort by their value, as the activity rows already do.
    private static Comparator<Map<ReportDimension, String>> groupOrder(List<ReportDimension> groupBy) {
        return (left, right) -> {
            int order = 0;
            for (int i = 0; i < groupBy.size() && order == 0; i++) {
                ReportDimension dim = groupBy.get(i);
                order = NULL_SAFE_DIMENSION_COMPARATOR.compare(left.get(dim), right.get(dim));
            }
            return order;
        };
    }

    // Every metric of the plan has its cell, in the column order of the plan.
    private static ReportRowDto rowOf(ReportPlan plan, Map<ReportDimension, String> dimensions,
                                      Map<ReportMetric, BigDecimal> known) {
        Map<ReportMetric, BigDecimal> values = new LinkedHashMap<>();
        for (ReportMetric metric : plan.metrics()) {
            values.put(metric, known.get(metric));
        }
        return ReportRowDto.builder()
                .dimensions(dimensions)
                .values(Collections.unmodifiableMap(values))
                .build();
    }
}

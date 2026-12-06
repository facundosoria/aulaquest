package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseSurveyCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiResult;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.KpiStatus;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.PlatformCsatAggregator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

// The scope reaches the database once, when the runner (or the export job)
// applies it. The strategy never opens a transaction of its own: it joins that
// one, and reads the repositories directly because the export job has no
// caller to resolve a scope for.
/**
 * Strategy of the survey family of a dynamic report (US-15, 15-T5): reads the
 * closed survey summaries of the scope and turns them into the four survey
 * metrics with the same anonymity rules as the CSAT KPIs, which are the
 * PAR-18 minimum sample and a closed survey (RF-ENC-13).
 */
@Service
@RequiredArgsConstructor
public class SurveyQueryStrategy {

    /** Stored survey counts of the cohorts. */
    private final SurveySummaryRepository surveySummaryRepository;

    /** Stored NPS counts of the cohorts. */
    private final SurveyNpsSummaryRepository surveyNpsSummaryRepository;

    /**
     * Runs the survey metrics of a plan; a value stays null (never zero) when the
     * survey is open, below the minimum or missing.
     * @param plan validated plan; its period does not apply
     * @param scope data the caller may read, already resolved
     * @param minimumSample minimum people to show the values (PAR-18)
     * @return one row per course if grouped by course, else one row
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReportRowDto> execute(ReportPlan plan, ReportScope scope, int minimumSample) {
        List<ReportMetric> metrics = plan.metrics().stream().filter(SurveyQueryStrategy::isRunnable).toList();
        if (metrics.isEmpty()) {
            return List.of();
        }
        List<CourseSurveyCounts> courses = coursesOf(scope);
        if (plan.groupBy().contains(ReportDimension.COURSE)) {
            return courses.stream()
                    .sorted(Comparator.comparing(CourseSurveyCounts::courseId))
                    .map(course -> rowOf(metrics, Map.of(ReportDimension.COURSE, course.courseId()),
                            CsatKpiCalculator.calculate(course.counts(), course.npsCounts(), minimumSample)))
                    .toList();
        }
        // The surveys of the courses that show their values are added up: a
        // course below the minimum never enters the total.
        CsatKpiResult overall = PlatformCsatAggregator.aggregate(courses, minimumSample).consolidated();
        return List.of(rowOf(metrics, Map.of(), overall));
    }

    /**
     * Tells whether the plan asks for a metric of the survey family.
     * @param plan validated plan
     * @return true when this strategy runs at least one metric of the plan
     */
    public static boolean runsAny(ReportPlan plan) {
        return plan.metrics().stream().anyMatch(SurveyQueryStrategy::isRunnable);
    }

    private static boolean isRunnable(ReportMetric metric) {
        MetricRules.Rule rule = MetricRules.ruleOf(metric);
        return rule.executable() && rule.family() == MetricRules.Family.SURVEY;
    }

    // A single course or every course of the scope; row level security
    // narrows the second one to the organization of the caller.
    private List<CourseSurveyCounts> coursesOf(ReportScope scope) {
        if (scope.isAllCourses()) {
            List<SurveySummary> summaries =
                    surveySummaryRepository.findByDimensionOrderByCourseIdAsc(SurveyDimension.COURSE);
            Map<String, NpsCounts> nps = surveyNpsSummaryRepository.findAll().stream()
                    .collect(Collectors.toMap(SurveyNpsSummary::getCourseId, SurveyNpsSummary::toCounts,
                            (first, second) -> first));
            return summaries.stream()
                    .map(summary -> new CourseSurveyCounts(summary.getCourseId(), summary.toCounts(),
                            nps.get(summary.getCourseId())))
                    .toList();
        }
        String courseId = scope.getCourseId();
        NpsCounts nps = surveyNpsSummaryRepository.findByCourseId(courseId).map(SurveyNpsSummary::toCounts)
                .orElse(null);
        return surveySummaryRepository.findByCourseIdAndDimension(courseId, SurveyDimension.COURSE)
                .map(summary -> new CourseSurveyCounts(courseId, summary.toCounts(), nps))
                .stream().toList();
    }

    private static ReportRowDto rowOf(List<ReportMetric> metrics, Map<ReportDimension, String> dimensions,
                                      CsatKpiResult kpi) {
        Map<ReportMetric, BigDecimal> values = new LinkedHashMap<>();
        for (ReportMetric metric : metrics) {
            values.put(metric, valueOf(metric, kpi));
        }
        return ReportRowDto.builder()
                .dimensions(Collections.unmodifiableMap(new LinkedHashMap<>(dimensions)))
                .values(Collections.unmodifiableMap(values))
                .build();
    }

    // Anything but an available KPI stays hidden, the answers count included:
    // below the minimum it would tell how small the group is.
    private static BigDecimal valueOf(ReportMetric metric, CsatKpiResult kpi) {
        if (kpi.status() != KpiStatus.AVAILABLE) {
            return null;
        }
        return switch (metric) {
            case CSAT_SATISFIED_PCT -> kpi.satisfactionPercent();
            case CSAT_DETRACTOR_PCT -> kpi.detractorsPercent();
            case SURVEY_RESPONSES -> BigDecimal.valueOf(kpi.responses());
            case SURVEY_ABSTENTIONS -> Optional.ofNullable(kpi.abstentions()).map(BigDecimal::valueOf)
                    .orElse(null);
            default -> null;
        };
    }
}

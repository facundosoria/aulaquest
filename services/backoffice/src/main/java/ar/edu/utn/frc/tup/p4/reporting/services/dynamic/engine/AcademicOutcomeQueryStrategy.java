package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortAcademicOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortAcademicOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// The scope reaches the database once, when the runner (or the export
// job) applies it. The strategy never opens a transaction of its own: it
// joins that one, and reads the repository directly because the export
// job has no caller to resolve a scope for.
/**
 * Strategy of the academic outcome family of a dynamic report: turns the
 * final academic status counts of each archived cohort (tpi-course#289)
 * into its promotion and dropout rates, as a percentage of its VALIDATED
 * enrollments. The codes of each rate are {@link ReportEngineProperties}.
 * Like the surveys, a cohort below the minimum sample (PAR-18) stays empty.
 */
@Service
@RequiredArgsConstructor
public class AcademicOutcomeQueryStrategy {

    /** Factor that turns a ratio into a percentage. */
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    /** Decimals of a percentage, the same as the survey metrics. */
    private static final int PERCENT_SCALE = 1;

    /** Stored counts of the archived cohorts. */
    private final CohortAcademicOutcomeRepository outcomeRepository;

    /** Which status codes are a promotion and which a dropout. */
    private final ReportEngineProperties properties;

    /**
     * Runs the academic outcome metrics of a plan; a value stays null
     * (never zero) when the cohort has no counts or is below the minimum.
     * @param plan validated plan; its period does not apply
     * @param scope data the caller may read, already resolved
     * @param minimumSample minimum people to show the values (PAR-18)
     * @return one row per cohort if grouped by course, else a single row
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReportRowDto> execute(ReportPlan plan, ReportScope scope,
                                      int minimumSample) {
        List<ReportMetric> metrics = plan.metrics().stream()
                .filter(AcademicOutcomeQueryStrategy::isRunnable).toList();
        if (metrics.isEmpty()) {
            return List.of();
        }
        List<CohortAcademicOutcome> cohorts = cohortsOf(scope);
        if (plan.groupBy().contains(ReportDimension.COURSE)) {
            return cohorts.stream()
                    .sorted(Comparator.comparing(
                            CohortAcademicOutcome::getCourseId))
                    .map(cohort -> rowOf(metrics,
                            Map.of(ReportDimension.COURSE,
                                    cohort.getCourseId()),
                            ratesOf(List.of(cohort), minimumSample)))
                    .toList();
        }
        // The cohorts that show their values are added up: a cohort below
        // the minimum never enters the total.
        return List.of(rowOf(metrics, Map.of(),
                ratesOf(cohorts, minimumSample)));
    }

    /**
     * Tells whether the plan asks for a metric of the academic outcome family.
     *
     * @param plan validated plan
     * @return true when this strategy runs at least one metric of the plan
     */
    public static boolean runsAny(ReportPlan plan) {
        return plan.metrics().stream()
                .anyMatch(AcademicOutcomeQueryStrategy::isRunnable);
    }

    private static boolean isRunnable(ReportMetric metric) {
        MetricRules.Rule rule = MetricRules.ruleOf(metric);
        return rule.executable()
                && rule.family() == MetricRules.Family.ACADEMIC_OUTCOME;
    }

    // A single cohort or every cohort of the scope; row level security
    // narrows the second one to the organization of the caller.
    private List<CohortAcademicOutcome> cohortsOf(ReportScope scope) {
        if (scope.isAllCourses()) {
            return outcomeRepository.findAllByOrderByCourseIdAsc();
        }
        return outcomeRepository.findById(scope.getCourseId()).stream()
                .toList();
    }

    // The rates of the cohorts that reach the minimum sample, if any does.
    private Optional<Rates> ratesOf(List<CohortAcademicOutcome> cohorts,
                                    int minimumSample) {
        // At least one person: a cohort with none has no rate.
        int needed = Math.max(minimumSample, 1);
        int validated = 0;
        int promoted = 0;
        int dropouts = 0;
        for (CohortAcademicOutcome cohort : cohorts) {
            if (cohort.getValidatedEnrollments() >= needed) {
                validated += cohort.getValidatedEnrollments();
                promoted += cohort.countOf(properties.getPromotedStatuses());
                dropouts += cohort.countOf(properties.getDropoutStatuses());
            }
        }
        return validated == 0
                ? Optional.empty()
                : Optional.of(new Rates(validated, promoted, dropouts));
    }

    private static ReportRowDto rowOf(List<ReportMetric> metrics,
                                      Map<ReportDimension, String> dimensions,
                                      Optional<Rates> rates) {
        Map<ReportMetric, BigDecimal> values = new LinkedHashMap<>();
        for (ReportMetric metric : metrics) {
            values.put(metric,
                    rates.map(found -> valueOf(metric, found)).orElse(null));
        }
        return ReportRowDto.builder()
                .dimensions(Collections.unmodifiableMap(
                        new LinkedHashMap<>(dimensions)))
                .values(Collections.unmodifiableMap(values))
                .build();
    }

    private static BigDecimal valueOf(ReportMetric metric, Rates rates) {
        return switch (metric) {
            case PROMOTION_RATE -> percent(rates.promoted(), rates.validated());
            case DROPOUT_RATE -> percent(rates.dropouts(), rates.validated());
            default -> null;
        };
    }

    private static BigDecimal percent(int count, int total) {
        return BigDecimal.valueOf(count).multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(total), PERCENT_SCALE,
                        RoundingMode.HALF_UP);
    }

    /**
     * Enrollments behind the rates of a cohort or of the cohorts added up.
     *
     * @param validated active VALIDATED enrollments, always above zero
     * @param promoted enrollments in a status that is a promotion
     * @param dropouts enrollments in a status that is a dropout
     */
    private record Rates(int validated, int promoted, int dropouts) {
    }
}

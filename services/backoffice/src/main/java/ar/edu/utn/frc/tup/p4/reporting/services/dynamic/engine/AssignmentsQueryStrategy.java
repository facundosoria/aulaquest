package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.PracticeCourseSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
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

// The scope reaches the database once, when the runner (or the export
// job) applies it. The strategy never opens a transaction of its own: it
// joins that one, and reads the repository directly because the export
// job has no caller to resolve a scope for.
/**
 * Strategy of the assignments family of a dynamic report: the late
 * submissions of each course, as Practicals (T05) counted them in its
 * course summary (tpi-practical-challenge#293). They are figures of the
 * course as of the last refresh, so the period of the report does not apply
 * and they are never grouped by week or challenge. A course Practicals has
 * no attempts for has no row, and its cell stays empty.
 */
@Service
@RequiredArgsConstructor
public class AssignmentsQueryStrategy {

    /** Stored counts of the courses. */
    private final PracticeCourseSummaryRepository summaryRepository;

    /**
     * Runs the assignments metrics of a plan; a value stays null (never
     * zero) when no course has counts.
     * @param plan validated plan; its period does not apply
     * @param scope data the caller may read, already resolved
     * @return one row per course if grouped by course, else a single row
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReportRowDto> execute(ReportPlan plan, ReportScope scope) {
        List<ReportMetric> metrics = plan.metrics().stream()
                .filter(AssignmentsQueryStrategy::isRunnable).toList();
        if (metrics.isEmpty()) {
            return List.of();
        }
        List<PracticeCourseSummary> courses = coursesOf(scope);
        if (plan.groupBy().contains(ReportDimension.COURSE)) {
            return courses.stream()
                    .sorted(Comparator.comparing(PracticeCourseSummary::getCourseId))
                    .map(course -> rowOf(metrics, Map.of(ReportDimension.COURSE, course.getCourseId()),
                            Optional.of(course.getAttemptsLate())))
                    .toList();
        }
        // The courses with counts are added up; none leaves the cell empty.
        Optional<Integer> total = courses.isEmpty()
                ? Optional.empty()
                : Optional.of(courses.stream().mapToInt(PracticeCourseSummary::getAttemptsLate).sum());
        return List.of(rowOf(metrics, Map.of(), total));
    }

    /**
     * Tells whether the plan asks for a metric of the assignments family.
     *
     * @param plan validated plan
     * @return true when this strategy runs at least one metric of the plan
     */
    public static boolean runsAny(ReportPlan plan) {
        return plan.metrics().stream().anyMatch(AssignmentsQueryStrategy::isRunnable);
    }

    private static boolean isRunnable(ReportMetric metric) {
        MetricRules.Rule rule = MetricRules.ruleOf(metric);
        return rule.executable() && rule.family() == MetricRules.Family.ASSIGNMENTS;
    }

    // A single course or every course of the scope; row level security
    // narrows the second one to the organization of the caller.
    private List<PracticeCourseSummary> coursesOf(ReportScope scope) {
        if (scope.isAllCourses()) {
            return summaryRepository.findAllByOrderByCourseIdAsc();
        }
        return summaryRepository.findById(scope.getCourseId()).stream().toList();
    }

    private static ReportRowDto rowOf(List<ReportMetric> metrics, Map<ReportDimension, String> dimensions,
                                      Optional<Integer> late) {
        Map<ReportMetric, BigDecimal> values = new LinkedHashMap<>();
        for (ReportMetric metric : metrics) {
            values.put(metric, late.map(BigDecimal::valueOf).orElse(null));
        }
        return ReportRowDto.builder()
                .dimensions(Collections.unmodifiableMap(new LinkedHashMap<>(dimensions)))
                .values(Collections.unmodifiableMap(values))
                .build();
    }
}

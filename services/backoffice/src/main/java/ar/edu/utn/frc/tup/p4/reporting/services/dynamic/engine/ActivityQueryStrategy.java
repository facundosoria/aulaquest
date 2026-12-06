package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic.AttemptEventRow;
import ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic.ReportAttemptEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// The scope reaches the database once, when the runner resolves it (V20).
// The strategy never opens a transaction of its own: it joins the one the
// scope was applied to, and a caller without one is rejected.
/**
 * Strategy of the activity family of a dynamic report (US-15): reads the
 * students of the scope and the attempts of the period, crosses them and
 * hands them to the aggregator.
 */
@Service
@RequiredArgsConstructor
public class ActivityQueryStrategy {

    /** Read model the population of the report comes from. */
    private final StudentActivitySummaryRepository studentRepository;

    /** Stored challenge events the attempts come from. */
    private final ReportAttemptEventRepository eventRepository;

    /** Reader of the payload of a challenge event. */
    private final AttemptFactParser parser;

    /** Limits of the engine: here, the most attempts a run may cover. */
    private final ReportEngineProperties properties;

    /** In-memory aggregator; it keeps no state between runs. */
    private final ActivityAggregator aggregator = new ActivityAggregator();

    /**
     * Runs the activity metrics of a plan inside the transaction its scope
     * was applied to. Metrics that are not executable are left out.
     * @param plan validated plan of the report
     * @param scope data the caller may read, already resolved
     * @return the rows of the report, ordered by the dimensions of the plan
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ReportRowDto> execute(ReportPlan plan, ReportScope scope) {
        List<ReportMetric> metrics = plan.metrics().stream()
                .filter(metric -> isRunnable(metric)).toList();
        if (metrics.isEmpty()) {
            return List.of();
        }
        ReportPlan runnable = new ReportPlan(metrics, plan.groupBy(), plan.riskLevels(), plan.period());
        List<StudentSnapshot> population = populationOf(scope);
        // The risk distribution is today's picture: alone, it needs no attempt.
        if (population.isEmpty() || metrics.stream().allMatch(ReportMetric.RISK_DISTRIBUTION::equals)) {
            return aggregator.aggregate(runnable, population, Stream.empty());
        }
        List<String> sourceTeams = metrics.stream().map(metric -> MetricRules.ruleOf(metric).sourceTeam())
                .distinct().toList();
        try (Stream<AttemptEventRow> rows = eventRepository.streamAttempts(scope.getOrganizationId(),
                sourceTeams, AttemptFactParser.EVENT_TYPES,
                plan.period().start().atOffset(ZoneOffset.UTC), plan.period().end().atOffset(ZoneOffset.UTC))) {
            return aggregator.aggregate(runnable, population, matchedFacts(rows, population));
        }
    }

    private static boolean isRunnable(ReportMetric metric) {
        MetricRules.Rule rule = MetricRules.ruleOf(metric);
        return rule.executable() && rule.family() == MetricRules.Family.ACTIVITY;
    }

    // Explicit barrier of the scope, on top of the row level security: the
    // population is always read by course, or as a whole only for the
    // platform scope of an ADMIN. It comes only from student_activity_summary:
    // a roster student without activity enters once the periodic
    // recalculation creates its row, as in the teacher panel.
    private List<StudentSnapshot> populationOf(ReportScope scope) {
        List<StudentActivitySummary> summaries = scope.isAllCourses()
                ? studentRepository.findAll()
                : studentRepository.findByCourseId(scope.getCourseId());
        return summaries.stream()
                .map(summary -> new StudentSnapshot(summary.getCourseId(), summary.getStudentId(),
                        summary.getRiskLevel()))
                .toList();
    }

    // The events table has no course column, so the attempts of the period are
    // crossed here with the population: what is outside the scope is dropped
    // before it is counted. The cap counts the attempts of the population of
    // the scope, before the risk filter of the plan is applied.
    private Stream<AttemptFact> matchedFacts(Stream<AttemptEventRow> rows, List<StudentSnapshot> population) {
        Set<List<String>> enrolments = population.stream()
                .map(student -> Arrays.asList(student.courseId(), student.studentId()))
                .collect(Collectors.toSet());
        AtomicLong matched = new AtomicLong();
        return rows
                .map(row -> parser.parse(row.getEventId(), row.getEventType(), row.getOccurredAt().toInstant(),
                        row.getPayload()))
                .flatMap(Optional::stream)
                // Arrays.asList, not List.of: a course or a student can be null
                .filter(fact -> enrolments.contains(Arrays.asList(fact.courseId(), fact.studentId())))
                .peek(fact -> checkCap(matched.incrementAndGet()));
    }

    private void checkCap(long matched) {
        if (matched > properties.getMaxFacts()) {
            throw new BusinessRuleViolationException(BackofficeErrorCode.BACKOFFICE_REPORT_TOO_LARGE,
                    Map.of("limit", properties.getMaxFacts(), "matched", matched),
                    "The report covers more than %d attempts; narrow its period or its course"
                            .formatted(properties.getMaxFacts()));
        }
    }
}

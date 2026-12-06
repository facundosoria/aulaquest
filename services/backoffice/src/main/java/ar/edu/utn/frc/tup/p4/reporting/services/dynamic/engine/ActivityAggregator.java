package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Groups the attempts of a dynamic report (US-15) by its dimensions and
 * computes the activity metrics of each group, in memory. Rows come out
 * ordered by their dimensions and never by a metric, so the result cannot
 * be read as a ranking.
 */
@NoArgsConstructor
public final class ActivityAggregator {

    /** Value of the challenge dimension when the event does not say which. */
    public static final String UNKNOWN_CHALLENGE = "UNKNOWN";

    /** Order of the risk levels in a report: the most urgent first. */
    private static final List<RiskLevel> RISK_ORDER = List.of(RiskLevel.RED, RiskLevel.YELLOW, RiskLevel.GREEN);

    /** Null-safe comparator for dimension string keys. */
    private static final Comparator<String> STRING_COMPARATOR = Comparator.nullsFirst(Comparator.naturalOrder());

    /**
     * Aggregates the attempts of the population inside [start, end) of the
     * period; students outside the risk filter are dropped by current level.
     * @param plan validated plan: metrics, group-by, risk filter and period
     * @param students population of the report, already limited to its scope
     * @param facts closed attempts read for the period
     * @return one row per group, ordered by the dimensions of the group-by
     */
    public List<ReportRowDto> aggregate(ReportPlan plan, Collection<StudentSnapshot> students,
                                        Stream<AttemptFact> facts) {
        Map<List<String>, StudentSnapshot> population = populationOf(plan, students);
        Map<List<String>, GroupAccumulator> groups = new TreeMap<>(keyOrder(plan.groupBy()));
        // Without WEEK or CHALLENGE a group exists even with no attempts (the
        // risk distribution needs it); otherwise groups come from attempts.
        boolean seeded = !plan.groupBy().contains(ReportDimension.WEEK)
                && !plan.groupBy().contains(ReportDimension.CHALLENGE);
        if (seeded) {
            seedGroups(plan.groupBy(), population.values(), groups);
        }
        facts.forEach(fact -> addFact(plan, population, groups, fact));
        return groups.entrySet().stream().map(group -> toRow(plan, group, seeded)).toList();
    }

    // Students that pass the risk filter (empty keeps all), by enrolment.
    private static Map<List<String>, StudentSnapshot> populationOf(ReportPlan plan,
                                                                    Collection<StudentSnapshot> students) {
        Map<List<String>, StudentSnapshot> population = new HashMap<>();
        for (StudentSnapshot student : students) {
            if (plan.riskLevels().isEmpty() || plan.riskLevels().contains(student.riskLevel())) {
                population.put(enrolmentOf(student.courseId(), student.studentId()), student);
            }
        }
        return population;
    }

    // Key of an enrolment. A roster row may lack its course and List.of
    // rejects null: one such row must not fail the whole report.
    private static List<String> enrolmentOf(String courseId, String studentId) {
        return Arrays.asList(courseId, studentId);
    }

    // One group per value of the student dimensions; no group-by: the total.
    private static void seedGroups(List<ReportDimension> groupBy, Collection<StudentSnapshot> population,
                                   Map<List<String>, GroupAccumulator> groups) {
        if (groupBy.isEmpty()) {
            groupOf(groups, List.of());
        }
        for (StudentSnapshot student : population) {
            List<String> key = groupBy.stream().map(dimension -> studentValue(dimension, student)).toList();
            groupOf(groups, key).addStudent();
        }
    }

    private static GroupAccumulator groupOf(Map<List<String>, GroupAccumulator> groups, List<String> key) {
        return groups.computeIfAbsent(key, created -> new GroupAccumulator());
    }

    // An attempt counts when its student is in the population and it falls
    // inside [start, end) of the period.
    private static void addFact(ReportPlan plan, Map<List<String>, StudentSnapshot> population,
                                Map<List<String>, GroupAccumulator> groups, AttemptFact fact) {
        StudentSnapshot student = population.get(enrolmentOf(fact.courseId(), fact.studentId()));
        Instant occurredAt = fact.occurredAt();
        if (student == null || occurredAt.isBefore(plan.period().start()) || !occurredAt.isBefore(plan.period().end())) {
            return;
        }
        List<String> key = plan.groupBy().stream().map(dimension -> factValue(dimension, plan, student, fact)).toList();
        groupOf(groups, key).addAttempt(student, fact, weekOf(plan, fact));
    }

    private static String studentValue(ReportDimension dimension, StudentSnapshot student) {
        return dimension == ReportDimension.RISK_LEVEL ? student.riskLevel().name() : student.courseId();
    }

    private static String factValue(ReportDimension dimension, ReportPlan plan, StudentSnapshot student,
                                    AttemptFact fact) {
        return switch (dimension) {
            case WEEK -> weekOf(plan, fact);
            case CHALLENGE -> fact.challengeId() == null ? UNKNOWN_CHALLENGE : fact.challengeId();
            default -> studentValue(dimension, student);
        };
    }

    // The ISO Monday of the attempt in the zone of the period.
    private static String weekOf(ReportPlan plan, AttemptFact fact) {
        return fact.occurredAt().atZone(plan.period().zone()).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
    }

    // Fixed order, dimension by dimension: risk levels by urgency; weeks,
    // courses and challenges by their text (ISO dates sort by time).
    private static Comparator<List<String>> keyOrder(List<ReportDimension> groupBy) {
        return (left, right) -> {
            int order = 0;
            for (int i = 0; i < groupBy.size() && order == 0; i++) {
                order = groupBy.get(i) == ReportDimension.RISK_LEVEL
                        ? Integer.compare(riskRank(left.get(i)), riskRank(right.get(i)))
                        : STRING_COMPARATOR.compare(left.get(i), right.get(i));
            }
            return order;
        };
    }

    private static int riskRank(String riskLevel) {
        if (riskLevel == null) {
            return Integer.MAX_VALUE;
        }
        try {
            int index = RISK_ORDER.indexOf(RiskLevel.valueOf(riskLevel));
            return index < 0 ? Integer.MAX_VALUE : index;
        } catch (IllegalArgumentException e) {
            return Integer.MAX_VALUE;
        }
    }

    // Maps keep the order of the plan; a value without data stays null.
    private static ReportRowDto toRow(ReportPlan plan, Map.Entry<List<String>, GroupAccumulator> group,
                                      boolean seeded) {
        Map<ReportDimension, String> dimensions = new LinkedHashMap<>();
        for (int i = 0; i < plan.groupBy().size(); i++) {
            dimensions.put(plan.groupBy().get(i), group.getKey().get(i));
        }
        Map<ReportMetric, BigDecimal> values = new LinkedHashMap<>();
        for (ReportMetric metric : plan.metrics()) {
            values.put(metric, valueOf(metric, group.getValue(), seeded));
        }
        return ReportRowDto.builder()
                .dimensions(Collections.unmodifiableMap(dimensions))
                .values(Collections.unmodifiableMap(values))
                .build();
    }

    // The risk distribution is the current picture of the students and ignores
    // the period: only groups created from the students can answer it.
    private static BigDecimal valueOf(ReportMetric metric, GroupAccumulator group, boolean seeded) {
        if (metric == ReportMetric.RISK_DISTRIBUTION) {
            return seeded ? group.studentCount() : null;
        }
        return group.valueOf(metric);
    }
}

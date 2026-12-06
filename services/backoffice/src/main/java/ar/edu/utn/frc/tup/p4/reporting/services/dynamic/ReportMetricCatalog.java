package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Catalog of the metrics of US-15: the closed allow-list with the theme that
 * supplies each metric and whether it can be used today. Pure: no Spring, no
 * I/O. The state of the contracts comes in as an argument. A retired metric
 * stays in the enum, because saved templates and exports name it, but the
 * catalog no longer offers it.
 */
public final class ReportMetricCatalog {

    /** This Backoffice: its own read models need no contract. */
    private static final String OWN_TEAM = "T12";

    /** Theme that supplies the challenge results. */
    private static final String CHALLENGES_TEAM = "T03";

    /** Theme of the survey summaries and the final status of cohorts. */
    private static final String COURSES_TEAM = "T02";

    /** Theme that supplies the practical deliveries. */
    private static final String PRACTICE_TEAM = "T05";

    /** How a metric becomes available. */
    private enum Rule {

        /** Computed from our own read models: always available. */
        OWN_DATA,

        /** Available once the contract with the source theme is agreed. */
        CONTRACT
    }

    /** Fixed part of each entry: metric, source and note. */
    private static final Map<ReportMetric, ReportMetricInfoDto> BASE = new EnumMap<>(ReportMetric.class);

    /** How each metric becomes available. */
    private static final Map<ReportMetric, Rule> RULES = new EnumMap<>(ReportMetric.class);

    /**
     * Metrics that left the catalog. Saved templates and export jobs still name
     * them, so they stay in the enum, but nobody is offered them.
     */
    private static final Set<ReportMetric> RETIRED = EnumSet.of(ReportMetric.AI_TUTOR_USAGE);

    static {
        define(ReportMetric.ACTIVE_STUDENTS, CHALLENGES_TEAM, Rule.CONTRACT, null);
        define(ReportMetric.WEEKLY_ACTIVITY, CHALLENGES_TEAM, Rule.CONTRACT, null);
        define(ReportMetric.RESOLUTION_PACE, CHALLENGES_TEAM, Rule.CONTRACT, null);
        define(ReportMetric.APPROVAL_RATE, CHALLENGES_TEAM, Rule.CONTRACT, null);
        define(ReportMetric.FAILURE_RATE, CHALLENGES_TEAM, Rule.CONTRACT, null);
        define(ReportMetric.AVG_RESOLUTION_TIME, CHALLENGES_TEAM, Rule.CONTRACT, null);
        define(ReportMetric.XP_EARNED, CHALLENGES_TEAM, Rule.CONTRACT,
                "Approximate: T10 owns the exact XP, which can drop retroactively.");
        define(ReportMetric.RISK_DISTRIBUTION, OWN_TEAM, Rule.OWN_DATA, null);
        define(ReportMetric.CSAT_SATISFIED_PCT, COURSES_TEAM, Rule.CONTRACT, surveyNote());
        define(ReportMetric.CSAT_DETRACTOR_PCT, COURSES_TEAM, Rule.CONTRACT, surveyNote());
        define(ReportMetric.SURVEY_RESPONSES, COURSES_TEAM, Rule.CONTRACT, surveyNote());
        define(ReportMetric.SURVEY_ABSTENTIONS, COURSES_TEAM, Rule.CONTRACT, surveyNote());
        define(ReportMetric.PROMOTION_RATE, COURSES_TEAM, Rule.CONTRACT, outcomeNote());
        define(ReportMetric.DROPOUT_RATE, COURSES_TEAM, Rule.CONTRACT, outcomeNote());
        define(ReportMetric.LATE_SUBMISSIONS, PRACTICE_TEAM, Rule.CONTRACT, practiceNote());
        for (ReportMetric metric : ReportMetric.values()) {
            if (!RETIRED.contains(metric) && !BASE.containsKey(metric)) {
                throw new IllegalStateException("The catalog has no entry for " + metric);
            }
        }
    }

    /** Static rules only: it must not be instantiated. */
    private ReportMetricCatalog() {
    }

    // Survey metrics are aggregated only: the same rule as the CSAT KPIs.
    /**
     * Note shared by the survey metrics.
     *
     * @return the warning about aggregation and the minimum sample
     */
    private static String surveyNote() {
        return "Aggregated only: a course shows its values once its survey closed and at least PAR-18 "
                + "people submitted it; otherwise its cells stay empty. Without grouping, the total adds up "
                + "only the courses that show their values, not every cohort. "
                + "The period of the report does not apply: the survey is the closed one of each course.";
    }

    // Promotion and dropout come from the status the teacher confirms.
    /**
     * Note shared by promotion and dropout.
     *
     * @return the warning about archived cohorts and the minimum sample
     */
    private static String outcomeNote() {
        return "Only archived cohorts have data: the final academic status is confirmed when the course "
                + "is archived, so a cohort that is still active shows empty cells, and so does one archived "
                + "before Courses started to send it. Aggregated only: a cohort shows its rates once at "
                + "least PAR-18 enrollments were validated. Both are a percentage of the validated "
                + "enrollments of the cohort. Without grouping, the total adds up only the cohorts that show "
                + "their values. The period of the report does not apply.";
    }

    // Late submissions are the count Practicals keeps for each course.
    /**
     * Note of the late submissions.
     *
     * @return the warning about the refresh and the period
     */
    private static String practiceNote() {
        return "Counts the attempts submitted after their deadline, as Practicals counts them for each "
                + "course. The figure is refreshed every few minutes and covers the whole course, so the "
                + "period of the report does not apply, and it can only be grouped by course. A course "
                + "without attempts shows empty cells. Without grouping, the total adds up the courses "
                + "that have figures.";
    }

    /**
     * Registers one metric of the catalog.
     *
     * @param metric the metric
     * @param sourceTeam theme that supplies it
     * @param rule how it becomes available
     * @param note caveat for the user, or null
     */
    private static void define(ReportMetric metric, String sourceTeam, Rule rule, String note) {
        BASE.put(metric, ReportMetricInfoDto.builder().metric(metric).sourceTeam(sourceTeam).note(note).build());
        RULES.put(metric, rule);
    }

    // A theme missing from the registry counts as not agreed. The entries
    // follow the declaration order of the enum, so the answer is stable.
    /**
     * Describes every metric of the allow-list against the state of the contracts.
     *
     * @param contractStatusByTeam state of the contract with each theme, by theme
     * @return one entry per offered metric, in declaration order
     */
    public static List<ReportMetricInfoDto> describeAll(Map<String, ContractStatus> contractStatusByTeam) {
        Objects.requireNonNull(contractStatusByTeam, "contractStatusByTeam");
        return List.of(ReportMetric.values()).stream()
                .filter(metric -> !RETIRED.contains(metric))
                .map(metric -> describe(metric, contractStatusByTeam))
                .toList();
    }

    /**
     * Builds the entry of one metric.
     *
     * @param metric the metric
     * @param contractStatusByTeam state of the contract with each theme
     * @return the entry with its availability and note
     */
    private static ReportMetricInfoDto describe(ReportMetric metric, Map<String, ContractStatus> contractStatusByTeam) {
        ReportMetricInfoDto base = BASE.get(metric);
        MetricAvailability availability = availabilityOf(RULES.get(metric), base.getSourceTeam(), contractStatusByTeam);
        return ReportMetricInfoDto.builder()
                .metric(metric)
                .sourceTeam(base.getSourceTeam())
                .availability(availability)
                .note(noteOf(base.getNote(), availability, base.getSourceTeam()))
                .build();
    }

    /**
     * Decides whether a metric can be used today.
     *
     * @param rule how the metric becomes available
     * @param sourceTeam theme that supplies it
     * @param contractStatusByTeam state of the contract with each theme
     * @return the availability
     */
    private static MetricAvailability availabilityOf(Rule rule, String sourceTeam,
                                                     Map<String, ContractStatus> contractStatusByTeam) {
        return switch (rule) {
            case OWN_DATA -> MetricAvailability.AVAILABLE;
            case CONTRACT -> contractStatusByTeam.get(sourceTeam) == ContractStatus.AGREED
                    ? MetricAvailability.AVAILABLE
                    : MetricAvailability.AWAITING_CONTRACT;
        };
    }

    /**
     * Picks the note of an entry: its own caveat, or why it waits.
     *
     * @param ownNote caveat of the metric, or null
     * @param availability availability of the metric
     * @param sourceTeam theme that supplies it
     * @return the note, or null when there is nothing to say
     */
    private static String noteOf(String ownNote, MetricAvailability availability, String sourceTeam) {
        if (ownNote != null) {
            return ownNote;
        }
        return availability == MetricAvailability.AWAITING_CONTRACT
                ? "Waiting for the agreed contract with " + sourceTeam + "."
                : null;
    }
}

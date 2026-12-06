package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Executable allow-list of the dynamic report engine (US-15). For every
 * metric it tells where the data comes from, which dimensions it may be
 * grouped by and whether it can be computed in Sprint 2. Nothing outside
 * this table is ever executed. Metrics about students count enrolments
 * (course, student), the unit of the read model.
 */
public final class MetricRules {

    /** Source theme of the challenge activity and of the risk read model. */
    private static final String CHALLENGES_TEAM = "T03";

    /** Source theme of the surveys and the final status of cohorts. */
    private static final String COURSES_TEAM = "T02";

    /** Source theme of the late submissions. */
    private static final String ASSIGNMENTS_TEAM = "T05";

    /** Families the engine has a strategy for; the rest never runs. */
    private static final Set<Family> FAMILIES_WITH_STRATEGY =
            Collections.unmodifiableSet(EnumSet.of(Family.ACTIVITY, Family.SURVEY, Family.ACADEMIC_OUTCOME,
                    Family.ASSIGNMENTS));

    /** Rule of every metric of the allow-list. */
    private static final Map<ReportMetric, Rule> RULES = buildRules();

    /** Not instantiable: the class only holds the static table. */
    private MetricRules() {
        // Utility class.
    }

    /** Family of a metric: its data source, which decides its strategy. */
    public enum Family {

        /** Challenge activity and risk, read from the T03 events. */
        ACTIVITY,

        /** Course surveys of T02, aggregated only. */
        SURVEY,

        /** Promotion and dropout, from the final status of the cohorts. */
        ACADEMIC_OUTCOME,

        /** Submissions of practical assignments, owned by T05. */
        ASSIGNMENTS
    }

    /**
     * Rule of one metric of the allow-list.
     * @param family family that decides which strategy computes it
     * @param sourceTeam source theme its data freshness depends on
     * @param allowedDimensions dimensions it may be grouped by
     * @param requiredDimensions dimensions the group-by must include
     * @param available whether its source data exists in Sprint 2
     */
    public record Rule(Family family, String sourceTeam, Set<ReportDimension> allowedDimensions,
                       Set<ReportDimension> requiredDimensions, boolean available) {

        /**
         * Tells whether the engine can compute the metric today.
         *
         * @return true when it is available and its family has a strategy
         */
        public boolean executable() {
            return available && FAMILIES_WITH_STRATEGY.contains(family);
        }
    }

    /**
     * Gives the rule of a metric.
     *
     * @param metric metric of the allow-list
     * @return its rule; every metric of the enum has one
     */
    public static Rule ruleOf(ReportMetric metric) {
        return RULES.get(metric);
    }

    // One row per metric, as agreed in the engine design.
    private static Map<ReportMetric, Rule> buildRules() {
        Set<ReportDimension> none = Set.of();
        Set<ReportDimension> onlyCourse = dimensions(ReportDimension.COURSE);
        Set<ReportDimension> onlyRiskLevel = dimensions(ReportDimension.RISK_LEVEL);
        Set<ReportDimension> riskLevelAndCourse = dimensions(ReportDimension.RISK_LEVEL, ReportDimension.COURSE);
        // A pace per challenge would divide by the students of one challenge only.
        Set<ReportDimension> allButChallenge =
                dimensions(ReportDimension.WEEK, ReportDimension.RISK_LEVEL, ReportDimension.COURSE);
        Set<ReportDimension> every = dimensions(ReportDimension.WEEK, ReportDimension.CHALLENGE,
                ReportDimension.RISK_LEVEL, ReportDimension.COURSE);

        Rule challengeActivity = new Rule(Family.ACTIVITY, CHALLENGES_TEAM, every, none, true);
        // T02 delivers the closed survey summary of each cohort (SURVEY_SUMMARY_CLOSED).
        Rule survey = new Rule(Family.SURVEY, COURSES_TEAM, onlyCourse, none, true);
        // T02 sends the final status counts of a cohort when it is archived.
        Rule outcome = new Rule(Family.ACADEMIC_OUTCOME, COURSES_TEAM, onlyCourse, none, true);
        // T05 answers the attempt counts of each course (tpi-practical-challenge#293).
        Rule assignments = new Rule(Family.ASSIGNMENTS, ASSIGNMENTS_TEAM, onlyCourse, none, true);

        Map<ReportMetric, Rule> rules = new EnumMap<>(ReportMetric.class);
        rules.put(ReportMetric.ACTIVE_STUDENTS, challengeActivity);
        rules.put(ReportMetric.WEEKLY_ACTIVITY, challengeActivity);
        rules.put(ReportMetric.RESOLUTION_PACE,
                new Rule(Family.ACTIVITY, CHALLENGES_TEAM, allButChallenge, none, true));
        rules.put(ReportMetric.APPROVAL_RATE, challengeActivity);
        rules.put(ReportMetric.FAILURE_RATE, challengeActivity);
        rules.put(ReportMetric.AVG_RESOLUTION_TIME, challengeActivity);
        rules.put(ReportMetric.XP_EARNED, challengeActivity);
        rules.put(ReportMetric.AI_TUTOR_USAGE, new Rule(Family.ACTIVITY, CHALLENGES_TEAM, every, none, false));
        rules.put(ReportMetric.RISK_DISTRIBUTION,
                new Rule(Family.ACTIVITY, CHALLENGES_TEAM, riskLevelAndCourse, onlyRiskLevel, true));
        rules.put(ReportMetric.CSAT_SATISFIED_PCT, survey);
        rules.put(ReportMetric.CSAT_DETRACTOR_PCT, survey);
        rules.put(ReportMetric.SURVEY_RESPONSES, survey);
        rules.put(ReportMetric.SURVEY_ABSTENTIONS, survey);
        rules.put(ReportMetric.PROMOTION_RATE, outcome);
        rules.put(ReportMetric.DROPOUT_RATE, outcome);
        // T05 answers the late attempts of each course: only per course.
        rules.put(ReportMetric.LATE_SUBMISSIONS, assignments);
        return Collections.unmodifiableMap(rules);
    }

    // Read-only set; dimensions are listed one by one on purpose.
    private static Set<ReportDimension> dimensions(ReportDimension first, ReportDimension... rest) {
        return Collections.unmodifiableSet(EnumSet.of(first, rest));
    }
}

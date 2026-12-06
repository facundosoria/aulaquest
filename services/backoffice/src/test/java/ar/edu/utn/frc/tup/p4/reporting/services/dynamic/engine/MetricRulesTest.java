package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
class MetricRulesTest {

    /** Parses "WEEK+COURSE" into a set; a missing value is the empty set. */
    private static Set<ReportDimension> dimensions(String names) {
        Set<ReportDimension> dimensions = EnumSet.noneOf(ReportDimension.class);
        if (names != null) {
            Arrays.stream(names.split("\\+")).map(ReportDimension::valueOf).forEach(dimensions::add);
        }
        return dimensions;
    }

    // Columns: metric, family, source theme, allowed, required, available in S2.
    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "ACTIVE_STUDENTS,     ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , true",
        "WEEKLY_ACTIVITY,     ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , true",
        "RESOLUTION_PACE,     ACTIVITY,    T03, WEEK+RISK_LEVEL+COURSE,                     , true",
        "APPROVAL_RATE,       ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , true",
        "FAILURE_RATE,        ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , true",
        "AVG_RESOLUTION_TIME, ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , true",
        "XP_EARNED,           ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , true",
        "AI_TUTOR_USAGE,      ACTIVITY,    T03, WEEK+CHALLENGE+RISK_LEVEL+COURSE,           , false",
        "RISK_DISTRIBUTION,   ACTIVITY,    T03, RISK_LEVEL+COURSE,                RISK_LEVEL, true",
        "CSAT_SATISFIED_PCT,  SURVEY,      T02, COURSE,                                     , true",
        "CSAT_DETRACTOR_PCT,  SURVEY,      T02, COURSE,                                     , true",
        "SURVEY_RESPONSES,    SURVEY,      T02, COURSE,                                     , true",
        "SURVEY_ABSTENTIONS,  SURVEY,      T02, COURSE,                                     , true",
        "PROMOTION_RATE,      ACADEMIC_OUTCOME, T02, COURSE,                                , true",
        "DROPOUT_RATE,        ACADEMIC_OUTCOME, T02, COURSE,                                , true",
        "LATE_SUBMISSIONS,    ASSIGNMENTS, T05, COURSE,                                     , true"
    })
    @DisplayName("ruleOf - every metric matches its row of the design table")
    void ruleOf_metricOfTheDesignTable_matchesItsRow(ReportMetric metric, MetricRules.Family family, String sourceTeam,
            String allowed, String required, boolean available) {
        // GIVEN / WHEN
        MetricRules.Rule rule = MetricRules.ruleOf(metric);

        // THEN
        assertEquals(family, rule.family());
        assertEquals(sourceTeam, rule.sourceTeam());
        assertEquals(dimensions(allowed), rule.allowedDimensions());
        assertEquals(dimensions(required), rule.requiredDimensions());
        assertEquals(available, rule.available());
        assertEquals(available, rule.executable());
    }

    @ParameterizedTest(name = "{0} available={1} gives executable={2}")
    @CsvSource({
        "ACTIVITY,    true,  true",
        "ACTIVITY,    false, false",
        "SURVEY,      true,  true",
        "ACADEMIC_OUTCOME, true, true",
        "ACADEMIC_OUTCOME, false, false",
        "ASSIGNMENTS, true,  true",
        "ASSIGNMENTS, false, false",
        "SURVEY,      false, false"
    })
    @DisplayName("executable - a metric runs only when it is available and its family has a strategy")
    void executable_familyAndAvailability_needsBoth(MetricRules.Family family, boolean available, boolean expected) {
        // GIVEN
        Set<ReportDimension> course = Set.of(ReportDimension.COURSE);
        MetricRules.Rule rule = new MetricRules.Rule(family, "T00", course, Set.of(), available);

        // WHEN
        boolean executable = rule.executable();

        // THEN
        assertEquals(expected, executable);
    }

    @ParameterizedTest
    @EnumSource(ReportMetric.class)
    @DisplayName("ruleOf - the dimension sets of a rule cannot be modified")
    void ruleOf_everyMetric_dimensionSetsAreUnmodifiable(ReportMetric metric) {
        // GIVEN
        MetricRules.Rule rule = MetricRules.ruleOf(metric);

        // WHEN / THEN
        assertThrows(UnsupportedOperationException.class, () -> rule.allowedDimensions().add(ReportDimension.WEEK));
        assertThrows(UnsupportedOperationException.class, () -> rule.requiredDimensions().add(ReportDimension.WEEK));
    }
}

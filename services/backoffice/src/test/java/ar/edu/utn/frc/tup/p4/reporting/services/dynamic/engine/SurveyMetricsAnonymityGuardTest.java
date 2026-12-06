package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Anonymity guard of the survey metrics in the dynamic report engine
 * (US-15, 15-T5). Survey answers may only be shown aggregated, with at least
 * PAR-18 people and once the survey closed (D-07, RF-ENC-13). SurveyQueryStrategy
 * applies both rules with CsatKpiCalculator (see SurveyQueryStrategyTest); these
 * tests keep the family exactly the four survey metrics, grouped only by course,
 * so a metric filed elsewhere or a smaller group cannot skip that strategy.
 */
@Tag("unit")
@DisplayName("Survey metrics only run through the strategy that applies PAR-18 (15-T5)")
class SurveyMetricsAnonymityGuardTest {

    /** The survey metrics of the allow-list; a new one must be added here on purpose. */
    private static final Set<ReportMetric> SURVEY_METRICS = EnumSet.of(ReportMetric.CSAT_SATISFIED_PCT,
            ReportMetric.CSAT_DETRACTOR_PCT, ReportMetric.SURVEY_RESPONSES, ReportMetric.SURVEY_ABSTENTIONS);

    /** What the failure tells whoever changes how a survey metric runs. */
    private static final String SURVEY_STRATEGY = "A survey metric must run only in SurveyQueryStrategy, which applies PAR-18 "
            + "and the closed survey rule with CsatKpiCalculator; see SurveyQueryStrategyTest.";

    @Test
    @DisplayName("The survey family holds exactly the four survey metrics, all from the courses theme (T02)")
    void ruleOf_surveyFamily_isExactlyTheSurveyMetrics() {
        // GIVEN
        ReportMetric[] metrics = ReportMetric.values();

        // WHEN
        Set<ReportMetric> surveyFamily = Arrays.stream(metrics)
                .filter(metric -> MetricRules.ruleOf(metric).family() == MetricRules.Family.SURVEY)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(ReportMetric.class)));

        // THEN: a survey metric filed under another family would skip this guard
        assertEquals(SURVEY_METRICS, surveyFamily);
        surveyFamily.forEach(metric -> assertEquals("T02", MetricRules.ruleOf(metric).sourceTeam(), metric::name));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ReportMetric.class,
            names = {"CSAT_SATISFIED_PCT", "CSAT_DETRACTOR_PCT", "SURVEY_RESPONSES", "SURVEY_ABSTENTIONS"})
    @DisplayName("A survey metric is executable, and its family is the survey one that applies PAR-18")
    void ruleOf_surveyMetric_isExecutableOnlyAsSurvey(ReportMetric metric) {
        // GIVEN
        MetricRules.Rule rule = MetricRules.ruleOf(metric);

        // WHEN
        boolean executable = rule.executable();

        // THEN
        assertTrue(executable, SURVEY_STRATEGY);
        assertEquals(MetricRules.Family.SURVEY, rule.family(), SURVEY_STRATEGY);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ReportMetric.class,
            names = {"CSAT_SATISFIED_PCT", "CSAT_DETRACTOR_PCT", "SURVEY_RESPONSES", "SURVEY_ABSTENTIONS"})
    @DisplayName("A survey metric is only grouped by course: never by week, challenge or risk level")
    void ruleOf_surveyMetric_isGroupedOnlyByCourse(ReportMetric metric) {
        // GIVEN
        MetricRules.Rule rule = MetricRules.ruleOf(metric);

        // WHEN
        Set<ReportDimension> allowed = rule.allowedDimensions();

        // THEN: a smaller group would cross the answers with subgroups of students
        assertEquals(EnumSet.of(ReportDimension.COURSE), allowed);
    }
}

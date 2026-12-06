package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.CHALLENGE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.COURSE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.RISK_LEVEL;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.WEEK;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.APPROVAL_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_DETRACTOR_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_SATISFIED_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.RISK_DISTRIBUTION;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.SURVEY_ABSTENTIONS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.SURVEY_RESPONSES;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.XP_EARNED;
import static ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel.GREEN;
import static ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel.RED;
import static ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel.YELLOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.params.provider.Arguments.arguments;

@Tag("unit")
class ReportDefinitionValidatorTest {

    private static final String BLANK_COURSE = "courseId must not be blank";

    private static final String NO_METRICS = "At least one metric is required";

    private static final String NEEDS_RISK_LEVEL = "Metric RISK_DISTRIBUTION requires grouping by RISK_LEVEL";

    private static final Set<ReportDimension> ALL = EnumSet.of(WEEK, CHALLENGE, RISK_LEVEL, COURSE);

    private static final Set<ReportDimension> ONLY_COURSE = EnumSet.of(COURSE);

    /** Metric x dimension matrix of the design, written by hand on purpose. */
    private static final Map<ReportMetric, Set<ReportDimension>> ALLOWED = allowedMatrix();

    private final ReportDefinitionValidator validator = new ReportDefinitionValidator();

    private static Map<ReportMetric, Set<ReportDimension>> allowedMatrix() {
        Map<ReportMetric, Set<ReportDimension>> matrix = new EnumMap<>(ReportMetric.class);
        matrix.put(ACTIVE_STUDENTS, ALL);
        matrix.put(ReportMetric.WEEKLY_ACTIVITY, ALL);
        matrix.put(ReportMetric.RESOLUTION_PACE, EnumSet.of(WEEK, RISK_LEVEL, COURSE));
        matrix.put(APPROVAL_RATE, ALL);
        matrix.put(ReportMetric.FAILURE_RATE, ALL);
        matrix.put(ReportMetric.AVG_RESOLUTION_TIME, ALL);
        matrix.put(ReportMetric.AI_TUTOR_USAGE, ALL);
        matrix.put(XP_EARNED, ALL);
        matrix.put(RISK_DISTRIBUTION, EnumSet.of(RISK_LEVEL, COURSE));
        matrix.put(CSAT_SATISFIED_PCT, ONLY_COURSE);
        matrix.put(CSAT_DETRACTOR_PCT, ONLY_COURSE);
        matrix.put(SURVEY_RESPONSES, ONLY_COURSE);
        matrix.put(SURVEY_ABSTENTIONS, ONLY_COURSE);
        matrix.put(ReportMetric.PROMOTION_RATE, ONLY_COURSE);
        matrix.put(ReportMetric.DROPOUT_RATE, ONLY_COURSE);
        matrix.put(ReportMetric.LATE_SUBMISSIONS, ONLY_COURSE);
        return matrix;
    }

    private static Stream<Arguments> allowedCombinations() {
        return combinations(true);
    }

    private static Stream<Arguments> forbiddenCombinations() {
        return combinations(false);
    }

    private static Stream<Arguments> combinations(boolean allowed) {
        return Arrays.stream(ReportMetric.values())
                .flatMap(metric -> Arrays.stream(ReportDimension.values())
                        .filter(dimension -> ALLOWED.get(metric).contains(dimension) == allowed)
                        .map(dimension -> arguments(metric, dimension)));
    }

    /** Group-by with the dimension under test plus the one the metric requires. */
    private static List<ReportDimension> groupByFor(ReportMetric metric, ReportDimension dimension) {
        List<ReportDimension> groupBy = new ArrayList<>();
        if (metric == RISK_DISTRIBUTION && dimension != RISK_LEVEL) {
            groupBy.add(RISK_LEVEL);
        }
        groupBy.add(dimension);
        return groupBy;
    }

    private static ReportConfigDto configOf(List<ReportMetric> metrics, List<ReportDimension> groupBy) {
        return ReportConfigDto.builder().courseId("course-1").metrics(metrics).groupBy(groupBy).build();
    }

    private static ReportConfigDto withCourse(String courseId) {
        return ReportConfigDto.builder().courseId(courseId).metrics(List.of(APPROVAL_RATE)).build();
    }

    private static ReportConfigDto withRiskLevels(ReportConfigDto config, List<RiskLevel> riskLevels) {
        config.setRiskLevels(riskLevels);
        return config;
    }

    private static Stream<Arguments> brokenDefinitions() {
        List<ReportMetric> approval = List.of(APPROVAL_RATE);
        List<ReportMetric> risk = List.of(RISK_DISTRIBUTION);
        Stream<Arguments> fixed = Stream.of(
                arguments("empty course id", withCourse(""), BLANK_COURSE),
                arguments("blank course id", withCourse("   "), BLANK_COURSE),
                arguments("tab and line break as course id", withCourse("\t\n"), BLANK_COURSE),
                arguments("course id of 65 characters", withCourse("c".repeat(65)),
                        "courseId must have at most 64 characters"),
                arguments("null metrics", configOf(null, List.of()), NO_METRICS),
                arguments("empty metrics", configOf(List.of(), List.of(WEEK)), NO_METRICS),
                arguments("null inside metrics", configOf(Arrays.asList(APPROVAL_RATE, null), List.of()),
                        "metrics must not contain null values"),
                arguments("null inside groupBy", configOf(approval, Arrays.asList(null, WEEK)),
                        "groupBy must not contain null values"),
                arguments("null inside riskLevels", withRiskLevels(configOf(approval, List.of()), Arrays.asList(RED, null)),
                        "riskLevels must not contain null values"),
                arguments("risk distribution without grouping", configOf(risk, List.of()), NEEDS_RISK_LEVEL),
                arguments("risk distribution grouped only by course", configOf(risk, List.of(COURSE)), NEEDS_RISK_LEVEL),
                arguments("one forbidden pair among valid metrics",
                        configOf(List.of(APPROVAL_RATE, CSAT_SATISFIED_PCT, ACTIVE_STUDENTS), List.of(COURSE, WEEK)),
                        "Metric CSAT_SATISFIED_PCT cannot be grouped by WEEK"));
        // The figures of a cohort (survey, final status, attempt counts) are never crossed with a risk level.
        Stream<Arguments> surveyWithRiskFilter = Stream.of(CSAT_SATISFIED_PCT, CSAT_DETRACTOR_PCT, SURVEY_RESPONSES,
                        SURVEY_ABSTENTIONS, ReportMetric.LATE_SUBMISSIONS)
                .map(survey -> arguments("risk level filter with " + survey,
                        withRiskLevels(configOf(List.of(APPROVAL_RATE, survey), List.of(COURSE)), List.of(RED)),
                        "Metric " + survey + " cannot be filtered by risk level"));
        return Stream.concat(fixed, surveyWithRiskFilter);
    }

    private InvalidReportDefinitionException assertRejected(ReportConfigDto config) {
        InvalidReportDefinitionException thrown = assertThrows(InvalidReportDefinitionException.class,
                () -> validator.validate(config));
        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        return thrown;
    }

    @Test
    @DisplayName("validate - a valid definition comes back as an equivalent read-only copy")
    void validate_validDefinition_returnsEquivalentReadOnlyCopy() {
        // GIVEN: a risk level filter is fine as long as no survey metric is asked
        ReportConfigDto config = ReportConfigDto.builder()
                .courseId("course-1")
                .metrics(new ArrayList<>(List.of(APPROVAL_RATE, RISK_DISTRIBUTION)))
                .groupBy(new ArrayList<>(List.of(COURSE, RISK_LEVEL)))
                .riskLevels(new ArrayList<>(List.of(RED, YELLOW)))
                .from(LocalDate.of(2026, 9, 1))
                .to(LocalDate.of(2026, 9, 30))
                .build();

        // WHEN
        ReportConfigDto validated = validator.validate(config);

        // THEN
        assertNotSame(config, validated);
        assertEquals("course-1", validated.getCourseId());
        assertEquals(List.of(APPROVAL_RATE, RISK_DISTRIBUTION), validated.getMetrics());
        assertEquals(List.of(COURSE, RISK_LEVEL), validated.getGroupBy());
        assertEquals(List.of(RED, YELLOW), validated.getRiskLevels());
        assertEquals(LocalDate.of(2026, 9, 1), validated.getFrom());
        assertEquals(LocalDate.of(2026, 9, 30), validated.getTo());
        assertThrows(UnsupportedOperationException.class, () -> validated.getMetrics().add(XP_EARNED));
        assertThrows(UnsupportedOperationException.class, () -> validated.getGroupBy().add(WEEK));
        assertThrows(UnsupportedOperationException.class, () -> validated.getRiskLevels().add(GREEN));
    }

    @Test
    @DisplayName("validate - only metrics is enough: null lists become empty, the rest stays null")
    void validate_onlyMetricsAndNullLists_returnsPlatformWideTotal() {
        // GIVEN
        ReportConfigDto config = ReportConfigDto.builder().metrics(List.of(ReportMetric.WEEKLY_ACTIVITY)).build();
        config.setGroupBy(null);
        config.setRiskLevels(null);

        // WHEN
        ReportConfigDto validated = validator.validate(config);

        // THEN
        assertNull(validated.getCourseId());
        assertEquals(List.of(ReportMetric.WEEKLY_ACTIVITY), validated.getMetrics());
        assertEquals(List.of(), validated.getGroupBy());
        assertEquals(List.of(), validated.getRiskLevels());
        assertNull(validated.getFrom());
        assertNull(validated.getTo());
    }

    @Test
    @DisplayName("validate - repeats are dropped and a 64-character course id is trimmed, input untouched")
    void validate_duplicatesAndPaddedCourseId_normalizesWithoutMutatingInput() {
        // GIVEN: 64 characters is the longest course id, the spaces around do not count
        String courseId = "c".repeat(64);
        String padded = "  " + courseId + "\t";
        ReportConfigDto config = ReportConfigDto.builder()
                .courseId(padded)
                .metrics(new ArrayList<>(List.of(XP_EARNED, APPROVAL_RATE, XP_EARNED)))
                .groupBy(List.of(WEEK, COURSE, WEEK, COURSE))
                .riskLevels(List.of(RED, RED, GREEN))
                .build();

        // WHEN
        ReportConfigDto validated = validator.validate(config);

        // THEN
        assertEquals(courseId, validated.getCourseId());
        assertEquals(List.of(XP_EARNED, APPROVAL_RATE), validated.getMetrics());
        assertEquals(List.of(WEEK, COURSE), validated.getGroupBy());
        assertEquals(List.of(RED, GREEN), validated.getRiskLevels());
        assertEquals(padded, config.getCourseId());
        assertEquals(List.of(XP_EARNED, APPROVAL_RATE, XP_EARNED), config.getMetrics());
        assertEquals(List.of(WEEK, COURSE, WEEK, COURSE), config.getGroupBy());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("brokenDefinitions")
    @DisplayName("validate - a definition that breaks a rule answers 400 with a clear message")
    void validate_brokenRule_throwsInvalidDefinition(String scenario, ReportConfigDto config, String message) {
        // GIVEN the broken definition of the scenario

        // WHEN
        InvalidReportDefinitionException thrown = assertRejected(config);

        // THEN
        assertEquals(message, thrown.getReason());
    }

    @ParameterizedTest(name = "{0} grouped by {1}")
    @MethodSource("allowedCombinations")
    @DisplayName("validate - every metric x dimension pair of the matrix is accepted")
    void validate_allowedCombination_isAccepted(ReportMetric metric, ReportDimension dimension) {
        // GIVEN
        List<ReportDimension> groupBy = groupByFor(metric, dimension);

        // WHEN
        ReportConfigDto validated = validator.validate(configOf(List.of(metric), groupBy));

        // THEN
        assertEquals(List.of(metric), validated.getMetrics());
        assertEquals(groupBy, validated.getGroupBy());
    }

    @ParameterizedTest(name = "{0} grouped by {1}")
    @MethodSource("forbiddenCombinations")
    @DisplayName("validate - every pair outside the matrix answers 400, available metric or not")
    void validate_forbiddenCombination_throwsInvalidDefinition(ReportMetric metric, ReportDimension dimension) {
        // GIVEN
        ReportConfigDto config = configOf(List.of(metric), groupByFor(metric, dimension));

        // WHEN
        InvalidReportDefinitionException thrown = assertRejected(config);

        // THEN
        assertEquals("Metric " + metric + " cannot be grouped by " + dimension, thrown.getReason());
    }

    @Test
    @DisplayName("allowedMatrix - the hand-written table has 40 allowed and 24 forbidden pairs")
    void allowedMatrix_handWrittenTable_coversEveryPair() {
        // GIVEN / WHEN
        long allowed = allowedCombinations().count();
        long forbidden = forbiddenCombinations().count();

        // THEN
        assertEquals(40, allowed);
        assertEquals(24, forbidden);
    }
}

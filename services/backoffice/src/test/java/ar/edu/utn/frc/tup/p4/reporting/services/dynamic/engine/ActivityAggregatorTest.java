package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.AttemptFact.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.CHALLENGE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.COURSE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.RISK_LEVEL;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.WEEK;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.ACTIVE_STUDENTS;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.APPROVAL_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.AVG_RESOLUTION_TIME;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.CSAT_SATISFIED_PCT;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.FAILURE_RATE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.RESOLUTION_PACE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.RISK_DISTRIBUTION;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.WEEKLY_ACTIVITY;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.XP_EARNED;
import static ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel.GREEN;
import static ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel.RED;
import static ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel.YELLOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class ActivityAggregatorTest {

    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");

    /** A Thursday at noon in Cordoba, well inside September. */
    private static final String MID_SEPTEMBER = "2026-09-10T15:00:00Z";

    private final ActivityAggregator aggregator = new ActivityAggregator();

    /** September 2026 in the given zone, as the period resolver would build it. */
    private static ReportPlan.Period september(ZoneId zone) {
        LocalDate from = LocalDate.of(2026, 9, 1);
        LocalDate to = LocalDate.of(2026, 9, 30);
        return new ReportPlan.Period(from, to, from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant(), zone);
    }

    private static ReportPlan plan(List<ReportMetric> metrics, List<ReportDimension> groupBy, RiskLevel... riskLevels) {
        return new ReportPlan(metrics, groupBy, List.of(riskLevels), september(CORDOBA));
    }

    private static StudentSnapshot student(String courseId, String studentId, RiskLevel riskLevel) {
        return new StudentSnapshot(courseId, studentId, riskLevel);
    }

    private static AttemptFact.AttemptFactBuilder attempt(String courseId, String studentId, String occurredAt) {
        return AttemptFact.builder()
                .courseId(courseId)
                .studentId(studentId)
                .challengeId("ch-1")
                .occurredAt(Instant.parse(occurredAt))
                .verdict(Verdict.APPROVED);
    }

    private static AttemptFact fact(String courseId, String studentId, String occurredAt) {
        return attempt(courseId, studentId, occurredAt).build();
    }

    private static List<String> column(List<ReportRowDto> rows, ReportDimension dimension) {
        return rows.stream().map(row -> row.getDimensions().get(dimension)).toList();
    }

    /** Checks one metric of every row, in order; numbers are compared by value. */
    private static void assertColumn(List<ReportRowDto> rows, ReportMetric metric, String... expected) {
        assertEquals(expected.length, rows.size());
        for (int i = 0; i < expected.length; i++) {
            assertNumber(expected[i], rows.get(i).getValues().get(metric));
        }
    }

    private static void assertNumber(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test
    @DisplayName("aggregate - without grouping there is one total row with every activity metric")
    void aggregate_noGroupBy_returnsSingleTotalRowWithEveryMetric() {
        // GIVEN: s-1 passes ch-1 and ch-2 and fails the last attempt of ch-3
        // (no time, no XP); s-2 aborts
        List<ReportMetric> metrics = List.of(XP_EARNED, ACTIVE_STUDENTS, WEEKLY_ACTIVITY, APPROVAL_RATE, FAILURE_RATE,
                AVG_RESOLUTION_TIME);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN), student("c-a", "s-2", RED));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).resolutionSeconds(new BigDecimal("300")).xp(new BigDecimal("100")).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-2").resolutionSeconds(new BigDecimal("501"))
                        .xp(new BigDecimal("150")).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-3").verdict(Verdict.DISAPPROVED).lastAttempt(true)
                        .build(),
                attempt("c-a", "s-2", MID_SEPTEMBER).verdict(Verdict.NONE).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertEquals(Map.of(), rows.get(0).getDimensions());
        assertEquals(metrics, List.copyOf(rows.get(0).getValues().keySet()));
        assertColumn(rows, ACTIVE_STUDENTS, "2");
        assertColumn(rows, WEEKLY_ACTIVITY, "4");
        assertColumn(rows, APPROVAL_RATE, "66.67");
        assertColumn(rows, FAILURE_RATE, "33.33");
        assertColumn(rows, AVG_RESOLUTION_TIME, "400.5");
        assertColumn(rows, XP_EARNED, "250");
    }

    @Test
    @DisplayName("aggregate - two failures and a pass on the same challenge: the challenge is approved")
    void aggregate_failuresThenPassOnSameChallenge_countsOneApprovedChallenge() {
        // GIVEN: 1 attempt plus 2 retries, the third one passes (PRD RF-DES-07)
        List<ReportMetric> metrics = List.of(WEEKLY_ACTIVITY, APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).lastAttempt(true).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertColumn(rows, WEEKLY_ACTIVITY, "3");
        assertColumn(rows, APPROVAL_RATE, "100");
        assertColumn(rows, FAILURE_RATE, "0");
    }

    @Test
    @DisplayName("aggregate - a failure with attempts left keeps the challenge open, outside the rates")
    void aggregate_failureWithAttemptsLeft_isNotAFailedChallenge() {
        // GIVEN: ch-1 failed for good, ch-2 failed with retries left, ch-3 passed
        List<ReportMetric> metrics = List.of(APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).lastAttempt(true).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-2").verdict(Verdict.DISAPPROVED).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-3").build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertColumn(rows, APPROVAL_RATE, "50");
        assertColumn(rows, FAILURE_RATE, "50");
    }

    @Test
    @DisplayName("aggregate - only open challenges: the rates are null, never zero")
    void aggregate_onlyOpenChallenges_ratesAreNull() {
        // GIVEN
        List<ReportMetric> metrics = List.of(APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertNull(rows.get(0).getValues().get(APPROVAL_RATE));
        assertNull(rows.get(0).getValues().get(FAILURE_RATE));
    }

    @Test
    @DisplayName("aggregate - a challenge failed for good and passed later counts once, as approved")
    void aggregate_failedThenApproved_passWins() {
        // GIVEN: the pass comes first in the stream, the order is not guaranteed
        List<ReportMetric> metrics = List.of(APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", "2026-09-20T15:00:00Z").build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).lastAttempt(true).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertColumn(rows, APPROVAL_RATE, "100");
        assertColumn(rows, FAILURE_RATE, "0");
    }

    @Test
    @DisplayName("aggregate - the same challenge of two students counts once per student")
    void aggregate_sameChallengeTwoStudents_countsEachStudent() {
        // GIVEN
        List<ReportMetric> metrics = List.of(APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN), student("c-a", "s-2", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).build(),
                attempt("c-a", "s-2", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).lastAttempt(true).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertColumn(rows, APPROVAL_RATE, "50");
        assertColumn(rows, FAILURE_RATE, "50");
    }

    @ParameterizedTest(name = "challengeType {0}")
    @CsvSource({"LIVES", "LLM"})
    @DisplayName("aggregate - challenges without a limit of attempts stay out of the rates, not of the activity")
    void aggregate_unlimitedChallengeType_isOutsideTheRates(String challengeType) {
        // GIVEN: ch-1 is NORMAL and passed; ch-2 has no limit and its failure is never final
        List<ReportMetric> metrics = List.of(WEEKLY_ACTIVITY, APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeType("NORMAL").build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-2").challengeType(challengeType)
                        .verdict(Verdict.DISAPPROVED).lastAttempt(true).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-3").challengeType(challengeType).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertColumn(rows, WEEKLY_ACTIVITY, "3");
        assertColumn(rows, APPROVAL_RATE, "100");
        assertColumn(rows, FAILURE_RATE, "0");
    }

    @Test
    @DisplayName("aggregate - an attempt without challenge id counts as activity, not in the rates")
    void aggregate_attemptWithoutChallengeId_isOutsideTheRates() {
        // GIVEN
        List<ReportMetric> metrics = List.of(WEEKLY_ACTIVITY, APPROVAL_RATE, FAILURE_RATE);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId(null).verdict(Verdict.DISAPPROVED).lastAttempt(true)
                        .build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        assertColumn(rows, WEEKLY_ACTIVITY, "2");
        assertColumn(rows, APPROVAL_RATE, "100");
        assertColumn(rows, FAILURE_RATE, "0");
    }

    @Test
    @DisplayName("aggregate - resolution pace is the challenges passed per active student per week (KPI-07)")
    void aggregate_resolutionPace_dividesPassedChallengesByActiveStudentWeeks() {
        // GIVEN: week of 09-07: s-1 passes ch-1 and ch-2, s-2 only fails;
        // week of 09-14: s-1 only fails
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN), student("c-a", "s-2", GREEN));
        List<AttemptFact> facts = List.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-2").build(),
                attempt("c-a", "s-2", MID_SEPTEMBER).verdict(Verdict.DISAPPROVED).build(),
                attempt("c-a", "s-1", "2026-09-16T15:00:00Z").challengeId("ch-3").verdict(Verdict.DISAPPROVED).build());

        // WHEN
        List<ReportRowDto> total = aggregator.aggregate(plan(List.of(RESOLUTION_PACE), List.of()), students,
                facts.stream());
        List<ReportRowDto> byWeek = aggregator.aggregate(plan(List.of(RESOLUTION_PACE), List.of(WEEK)), students,
                facts.stream());

        // THEN: 2 passed over 3 active student-weeks; 2 over 2, then 0 over 1
        assertColumn(total, RESOLUTION_PACE, "0.67");
        assertEquals(List.of("2026-09-07", "2026-09-14"), column(byWeek, WEEK));
        assertColumn(byWeek, RESOLUTION_PACE, "1", "0");
    }

    @Test
    @DisplayName("aggregate - the pace counts each challenge once and LLM ones too, never a life recovery")
    void aggregate_resolutionPace_countsDistinctChallengesButLifeRecovery() {
        // GIVEN: one student, one week: ch-1 passed twice, an LLM and a LIVES challenge passed
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-2").challengeType("LLM").build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-3").challengeType("LIVES").build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(RESOLUTION_PACE), List.of()), students, facts);

        // THEN
        assertColumn(rows, RESOLUTION_PACE, "2");
    }

    @Test
    @DisplayName("aggregate - without active students the pace is null, never zero")
    void aggregate_resolutionPaceWithoutActivity_isNull() {
        // GIVEN
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(RESOLUTION_PACE), List.of()), students,
                Stream.of());

        // THEN
        assertNull(rows.get(0).getValues().get(RESOLUTION_PACE));
    }

    @Test
    @DisplayName("aggregate - only aborted attempts: activity counts, rates and averages are null")
    void aggregate_onlyAbortedAttempts_ratesAreNull() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ACTIVE_STUDENTS, WEEKLY_ACTIVITY, APPROVAL_RATE, FAILURE_RATE,
                AVG_RESOLUTION_TIME, XP_EARNED);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.NONE).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).verdict(Verdict.NONE).build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), students, facts);

        // THEN
        Map<ReportMetric, BigDecimal> values = rows.get(0).getValues();
        assertColumn(rows, ACTIVE_STUDENTS, "1");
        assertColumn(rows, WEEKLY_ACTIVITY, "2");
        assertTrue(values.keySet().containsAll(metrics));
        assertNull(values.get(APPROVAL_RATE));
        assertNull(values.get(FAILURE_RATE));
        assertNull(values.get(AVG_RESOLUTION_TIME));
        assertNull(values.get(XP_EARNED));
    }

    @Test
    @DisplayName("aggregate - without students or attempts the total row is still there, with zeros")
    void aggregate_nothingToCount_stillReturnsTotalRow() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ACTIVE_STUDENTS, WEEKLY_ACTIVITY, APPROVAL_RATE, RISK_DISTRIBUTION);

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of()), List.of(), Stream.of());

        // THEN
        assertColumn(rows, ACTIVE_STUDENTS, "0");
        assertColumn(rows, WEEKLY_ACTIVITY, "0");
        assertColumn(rows, RISK_DISTRIBUTION, "0");
        assertNull(rows.get(0).getValues().get(APPROVAL_RATE));
    }

    @Test
    @DisplayName("aggregate - a student of two courses counts once per enrolment, like the risk picture")
    void aggregate_sameStudentInTwoCourses_countsEachEnrolment() {
        // GIVEN
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN), student("c-b", "s-1", RED));
        Stream<AttemptFact> facts = Stream.of(fact("c-a", "s-1", MID_SEPTEMBER), fact("c-a", "s-1", MID_SEPTEMBER),
                fact("c-b", "s-1", MID_SEPTEMBER));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(ACTIVE_STUDENTS, RISK_DISTRIBUTION), List.of()),
                students, facts);

        // THEN
        assertColumn(rows, ACTIVE_STUDENTS, "2");
        assertColumn(rows, RISK_DISTRIBUTION, "2");
    }

    // Both instants are already Monday the 14th in UTC: Sunday 23:30 and
    // Monday 00:10 in Cordoba.
    @ParameterizedTest(name = "period in {0}")
    @CsvSource({
        "America/Argentina/Cordoba, 2026-09-07+2026-09-14, 1+1",
        "UTC,                       2026-09-14,            2"
    })
    @DisplayName("aggregate - the week is the ISO Monday in the zone of the period, never a fixed zone")
    void aggregate_weekEdge_splitsAtMidnightOfThePeriodZone(ZoneId zone, String weeks, String counts) {
        // GIVEN
        ReportPlan plan = new ReportPlan(List.of(WEEKLY_ACTIVITY), List.of(WEEK), List.of(), september(zone));
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "s-1", "2026-09-14T02:30:00Z"),
                fact("c-a", "s-1", "2026-09-14T03:10:00Z"));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan, students, facts);

        // THEN
        assertEquals(List.of(weeks.split("\\+")), column(rows, WEEK));
        assertColumn(rows, WEEKLY_ACTIVITY, counts.split("\\+"));
    }

    @Test
    @DisplayName("aggregate - the period is [start, end): its week may start on an earlier Monday")
    void aggregate_periodBounds_areHalfOpen() {
        // GIVEN: September in Cordoba is [09-01T03:00Z, 10-01T03:00Z); 09-01 is a Tuesday
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "s-1", "2026-09-01T02:59:59Z"),
                fact("c-a", "s-1", "2026-09-01T03:00:00Z"),
                fact("c-a", "s-1", "2026-10-01T02:59:59Z"),
                fact("c-a", "s-1", "2026-10-01T03:00:00Z"));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(WEEKLY_ACTIVITY), List.of(WEEK)), students, facts);

        // THEN
        assertEquals(List.of("2026-08-31", "2026-09-28"), column(rows, WEEK));
        assertColumn(rows, WEEKLY_ACTIVITY, "1", "1");
    }

    @Test
    @DisplayName("aggregate - by challenge: alphabetical, UNKNOWN when the event does not say which")
    void aggregate_groupByChallenge_ordersAlphabeticallyWithUnknown() {
        // GIVEN
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-b").build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId(null).build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-a").build(),
                attempt("c-a", "s-1", MID_SEPTEMBER).challengeId("ch-b").build());

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(WEEKLY_ACTIVITY), List.of(CHALLENGE)), students,
                facts);

        // THEN
        assertEquals(List.of("UNKNOWN", "ch-a", "ch-b"), column(rows, CHALLENGE));
        assertColumn(rows, WEEKLY_ACTIVITY, "1", "1", "2");
    }

    @Test
    @DisplayName("aggregate - by risk level: RED, YELLOW, GREEN, every level with students shows up")
    void aggregate_groupByRiskLevel_seedsGroupsFromStudents() {
        // GIVEN: the risk distribution is today's picture, so the period does not matter
        List<ReportMetric> metrics = List.of(RISK_DISTRIBUTION, ACTIVE_STUDENTS);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN), student("c-a", "s-2", RED),
                student("c-a", "s-3", YELLOW), student("c-a", "s-4", RED));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "s-1", MID_SEPTEMBER),
                fact("c-a", "s-2", "2026-08-15T15:00:00Z"));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of(RISK_LEVEL)), students, facts);

        // THEN
        assertEquals(List.of("RED", "YELLOW", "GREEN"), column(rows, RISK_LEVEL));
        assertColumn(rows, RISK_DISTRIBUTION, "2", "1", "1");
        assertColumn(rows, ACTIVE_STUDENTS, "0", "0", "1");
    }

    @Test
    @DisplayName("aggregate - by course and risk level: keys follow the group-by order")
    void aggregate_groupByCourseAndRiskLevel_ordersByEachDimension() {
        // GIVEN: s-1 is in two courses with a different level in each one
        List<StudentSnapshot> students = List.of(student("c-b", "s-1", RED), student("c-a", "s-1", GREEN),
                student("c-a", "s-2", RED), student("c-a", "s-3", RED));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(RISK_DISTRIBUTION), List.of(COURSE, RISK_LEVEL)),
                students, Stream.of());

        // THEN
        assertEquals(List.of(COURSE, RISK_LEVEL), List.copyOf(rows.get(0).getDimensions().keySet()));
        assertEquals(List.of("c-a", "c-a", "c-b"), column(rows, COURSE));
        assertEquals(List.of("RED", "GREEN", "RED"), column(rows, RISK_LEVEL));
        assertColumn(rows, RISK_DISTRIBUTION, "2", "1", "1");
    }

    @Test
    @DisplayName("aggregate - the risk filter keeps students by their current level; empty means all")
    void aggregate_riskLevelFilter_keepsOnlyThoseStudents() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ACTIVE_STUDENTS, WEEKLY_ACTIVITY, RISK_DISTRIBUTION);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", RED), student("c-a", "s-2", GREEN),
                student("c-a", "s-3", YELLOW));
        List<AttemptFact> facts = List.of(fact("c-a", "s-1", MID_SEPTEMBER), fact("c-a", "s-2", MID_SEPTEMBER),
                fact("c-a", "s-2", MID_SEPTEMBER), fact("c-a", "s-3", MID_SEPTEMBER));

        // WHEN
        List<ReportRowDto> filtered = aggregator.aggregate(plan(metrics, List.of(RISK_LEVEL), RED, YELLOW), students,
                facts.stream());
        List<ReportRowDto> all = aggregator.aggregate(plan(metrics, List.of()), students, facts.stream());

        // THEN
        assertEquals(List.of("RED", "YELLOW"), column(filtered, RISK_LEVEL));
        assertColumn(filtered, WEEKLY_ACTIVITY, "1", "1");
        assertColumn(all, ACTIVE_STUDENTS, "3");
        assertColumn(all, WEEKLY_ACTIVITY, "4");
        assertColumn(all, RISK_DISTRIBUTION, "3");
    }

    @Test
    @DisplayName("aggregate - attempts of students outside the given population never count")
    void aggregate_factsOutsidePopulation_areIgnored() {
        // GIVEN: only (c-a, s-1) is in scope; the same student id in c-b is someone else's data
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "s-1", MID_SEPTEMBER),
                fact("c-a", "ghost", MID_SEPTEMBER),
                fact("c-b", "s-1", MID_SEPTEMBER));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(WEEKLY_ACTIVITY, ACTIVE_STUDENTS), List.of(COURSE)),
                students, facts);

        // THEN
        assertEquals(List.of("c-a"), column(rows, COURSE));
        assertColumn(rows, WEEKLY_ACTIVITY, "1");
        assertColumn(rows, ACTIVE_STUDENTS, "1");
    }

    @Test
    @DisplayName("aggregate - rows are ordered by their dimensions, never by a metric (no ranking)")
    void aggregate_groupByCourseAndWeek_neverOrdersByMetric() {
        // GIVEN: the busiest group is the last one by key and the quietest is in the middle
        List<StudentSnapshot> students = List.of(student("c-b", "s-9", GREEN), student("c-a", "s-1", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-b", "s-9", "2026-09-16T15:00:00Z"), fact("c-b", "s-9", "2026-09-16T15:00:00Z"),
                fact("c-b", "s-9", "2026-09-16T15:00:00Z"),
                fact("c-a", "s-1", "2026-09-16T15:00:00Z"),
                fact("c-a", "s-1", "2026-09-09T15:00:00Z"), fact("c-a", "s-1", "2026-09-09T15:00:00Z"));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(WEEKLY_ACTIVITY), List.of(COURSE, WEEK)), students,
                facts);

        // THEN
        assertEquals(List.of("c-a", "c-a", "c-b"), column(rows, COURSE));
        assertEquals(List.of("2026-09-07", "2026-09-14", "2026-09-14"), column(rows, WEEK));
        assertColumn(rows, WEEKLY_ACTIVITY, "2", "1", "3");
    }

    @Test
    @DisplayName("aggregate - grouped by week or challenge, groups come from attempts only")
    void aggregate_factDrivenWithoutFacts_returnsNoRows() {
        // GIVEN
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(ACTIVE_STUDENTS), List.of(RISK_LEVEL, CHALLENGE)),
                students, Stream.of());

        // THEN
        assertEquals(List.of(), rows);
    }

    @Test
    @DisplayName("aggregate - a metric the activity family cannot compute stays null, never a guess")
    void aggregate_metricWithoutData_isNull() {
        // GIVEN: the validator forbids both; the aggregator still must not invent a value
        List<ReportMetric> metrics = List.of(CSAT_SATISFIED_PCT, RISK_DISTRIBUTION, WEEKLY_ACTIVITY);
        List<StudentSnapshot> students = List.of(student("c-a", "s-1", GREEN));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of(WEEK)), students,
                Stream.of(fact("c-a", "s-1", MID_SEPTEMBER)));

        // THEN
        Map<ReportMetric, BigDecimal> values = rows.get(0).getValues();
        assertEquals(metrics, List.copyOf(values.keySet()));
        assertNull(values.get(CSAT_SATISFIED_PCT));
        assertNull(values.get(RISK_DISTRIBUTION));
        assertColumn(rows, WEEKLY_ACTIVITY, "1");
    }

    @Test
    @DisplayName("aggregate - no row ever exposes a student id, whatever the grouping")
    void aggregate_everyDimension_neverExposesStudentIds() {
        // GIVEN
        List<ReportDimension> groupBy = List.of(WEEK, CHALLENGE, RISK_LEVEL, COURSE);
        List<StudentSnapshot> students = List.of(student("c-a", "student-secret-1", RED),
                student("c-a", "student-secret-2", GREEN));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "student-secret-1", MID_SEPTEMBER),
                fact("c-a", "student-secret-2", MID_SEPTEMBER));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(ACTIVE_STUDENTS), groupBy), students, facts);

        // THEN
        assertColumn(rows, ACTIVE_STUDENTS, "1", "1");
        for (ReportRowDto row : rows) {
            assertEquals(groupBy, List.copyOf(row.getDimensions().keySet()));
            assertEquals(List.of("2026-09-07", "ch-1", "c-a"), List.of(row.getDimensions().get(WEEK),
                    row.getDimensions().get(CHALLENGE), row.getDimensions().get(COURSE)));
            assertFalse(row.getDimensions().values().stream().anyMatch(value -> value.contains("secret")));
        }
    }
    @Test
    @DisplayName("aggregate - null or unknown dimension values in key order sort cleanly without NullPointerException")
    void aggregate_nullOrUnknownDimensionValues_sortsWithoutNpe() {
        // GIVEN
        List<ReportDimension> groupBy = List.of(COURSE, RISK_LEVEL);
        List<StudentSnapshot> students = List.of(
                student(null, "s-null-course", GREEN),
                student("c-a", "s-1", RED),
                student("c-b", "s-2", YELLOW));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "s-1", MID_SEPTEMBER),
                fact("c-b", "s-2", MID_SEPTEMBER));

        // WHEN
        List<ReportRowDto> rows = aggregator.aggregate(plan(List.of(WEEKLY_ACTIVITY), groupBy), students, facts);

        // THEN
        assertNotNull(rows);
        assertFalse(rows.isEmpty());
        // Null course sorts first due to nullsFirst
        assertEquals(null, rows.get(0).getDimensions().get(COURSE));
    }

    @Test
    @DisplayName("aggregate - a student without course among the population never breaks the attempts of others")
    void aggregate_studentWithoutCourseInPopulation_countsTheOthersWithoutNpe() {
        // GIVEN: an attempt always has a course, but a snapshot may not
        List<ReportMetric> metrics = List.of(ACTIVE_STUDENTS, WEEKLY_ACTIVITY, APPROVAL_RATE, RESOLUTION_PACE);
        List<StudentSnapshot> students = List.of(student(null, "s-1", GREEN), student("c-a", "s-2", RED));
        Stream<AttemptFact> facts = Stream.of(
                fact("c-a", "s-1", MID_SEPTEMBER),
                fact("c-a", "s-2", MID_SEPTEMBER),
                attempt("c-a", "s-2", MID_SEPTEMBER).challengeId("ch-2").build());

        // WHEN: grouped by week, so groups come only from matched attempts
        List<ReportRowDto> rows = aggregator.aggregate(plan(metrics, List.of(WEEK)), students, facts);

        // THEN: s-1 of c-a is not the course-less snapshot, so only s-2 counts
        assertEquals(1, rows.size());
        assertColumn(rows, ACTIVE_STUDENTS, "1");
        assertColumn(rows, APPROVAL_RATE, "100");
    }
}

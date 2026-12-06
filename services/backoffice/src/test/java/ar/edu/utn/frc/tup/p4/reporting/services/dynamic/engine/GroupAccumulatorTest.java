package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.AttemptFact.Verdict;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("unit")
@DisplayName("GroupAccumulator Tests")
class GroupAccumulatorTest {

    private static final String WEEK_1 = "2026-10-05";
    private static final String WEEK_2 = "2026-10-12";

    private GroupAccumulator group;
    private StudentSnapshot ana;
    private StudentSnapshot beto;

    @BeforeEach
    void setUp() {
        group = new GroupAccumulator();
        ana = new StudentSnapshot("C1", "ana", null);
        beto = new StudentSnapshot("C1", "beto", null);
    }

    private static AttemptFact fact(String student, String challenge, String type, Verdict verdict,
                                    boolean last, String seconds, String xp) {
        return new AttemptFact("C1", student, challenge, type, Instant.parse("2026-10-06T10:00:00Z"), verdict, last,
                seconds == null ? null : new BigDecimal(seconds), xp == null ? null : new BigDecimal(xp));
    }

    private static AttemptFact simple(String student, String challenge, Verdict verdict, boolean last) {
        return fact(student, challenge, "NORMAL", verdict, last, null, null);
    }

    @Test
    @DisplayName("an empty group has no rates, no averages and no XP")
    void emptyGroupHasNoData() {
        assertNull(group.valueOf(ReportMetric.APPROVAL_RATE));
        assertNull(group.valueOf(ReportMetric.FAILURE_RATE));
        assertNull(group.valueOf(ReportMetric.AVG_RESOLUTION_TIME));
        assertNull(group.valueOf(ReportMetric.RESOLUTION_PACE));
        assertNull(group.valueOf(ReportMetric.XP_EARNED));
        assertEquals(BigDecimal.ZERO, group.valueOf(ReportMetric.ACTIVE_STUDENTS));
        assertEquals(BigDecimal.ZERO, group.valueOf(ReportMetric.WEEKLY_ACTIVITY));
    }

    @Test
    @DisplayName("addStudent feeds the population size, not the active students")
    void addStudentCountsPopulation() {
        group.addStudent();
        group.addStudent();

        assertEquals(BigDecimal.valueOf(2), group.studentCount());
        assertEquals(BigDecimal.ZERO, group.valueOf(ReportMetric.ACTIVE_STUDENTS));
    }

    @Test
    @DisplayName("activity counts every attempt but active students count each enrolment once")
    void activityVersusActiveStudents() {
        group.addAttempt(ana, simple("ana", "x", Verdict.NONE, false), WEEK_1);
        group.addAttempt(ana, simple("ana", "y", Verdict.NONE, false), WEEK_1);
        group.addAttempt(beto, simple("beto", "x", Verdict.NONE, false), WEEK_1);

        assertEquals(BigDecimal.valueOf(3), group.valueOf(ReportMetric.WEEKLY_ACTIVITY));
        assertEquals(BigDecimal.valueOf(2), group.valueOf(ReportMetric.ACTIVE_STUDENTS));
    }

    @Test
    @DisplayName("a failure with attempts left stays open and outside the rates")
    void failureWithAttemptsLeftIsNotSettled() {
        group.addAttempt(ana, simple("ana", "x", Verdict.DISAPPROVED, false), WEEK_1);

        assertNull(group.valueOf(ReportMetric.APPROVAL_RATE));
        assertNull(group.valueOf(ReportMetric.FAILURE_RATE));
    }

    @Test
    @DisplayName("a pass wins over a failed last attempt, whatever the arrival order")
    void passWinsOverFailure() {
        group.addAttempt(ana, simple("ana", "x", Verdict.DISAPPROVED, true), WEEK_1);
        group.addAttempt(ana, simple("ana", "x", Verdict.APPROVED, false), WEEK_1);

        assertEquals(new BigDecimal("100.00"), group.valueOf(ReportMetric.APPROVAL_RATE));
        assertEquals(new BigDecimal("0.00"), group.valueOf(ReportMetric.FAILURE_RATE));
    }

    @Test
    @DisplayName("rates are percentages over approved plus failed challenges, rounded half up")
    void ratesOverSettledChallenges() {
        group.addAttempt(ana, simple("ana", "a", Verdict.APPROVED, false), WEEK_1);
        group.addAttempt(ana, simple("ana", "b", Verdict.DISAPPROVED, true), WEEK_1);
        group.addAttempt(beto, simple("beto", "a", Verdict.DISAPPROVED, true), WEEK_1);

        assertEquals(new BigDecimal("33.33"), group.valueOf(ReportMetric.APPROVAL_RATE));
        assertEquals(new BigDecimal("66.67"), group.valueOf(ReportMetric.FAILURE_RATE));
    }

    @Test
    @DisplayName("LLM and LIVES challenges and attempts without id never reach the rates")
    void unlimitedTypesAndMissingIdStayOutOfRates() {
        group.addAttempt(ana, fact("ana", "l1", "LLM", Verdict.APPROVED, false, null, null), WEEK_1);
        group.addAttempt(ana, fact("ana", "v1", "LIVES", Verdict.DISAPPROVED, true, null, null), WEEK_1);
        group.addAttempt(ana, fact("ana", null, "NORMAL", Verdict.APPROVED, false, null, null), WEEK_1);

        assertNull(group.valueOf(ReportMetric.APPROVAL_RATE));
        assertNull(group.valueOf(ReportMetric.FAILURE_RATE));
    }

    @Test
    @DisplayName("pace counts passed challenges once, includes LLM, excludes life recovery")
    void paceCountsProgressPerActiveStudentWeek() {
        group.addAttempt(ana, fact("ana", "n1", "NORMAL", Verdict.APPROVED, false, null, null), WEEK_1);
        group.addAttempt(ana, fact("ana", "n1", "NORMAL", Verdict.APPROVED, false, null, null), WEEK_1);
        group.addAttempt(ana, fact("ana", "l1", "LLM", Verdict.APPROVED, false, null, null), WEEK_2);
        group.addAttempt(ana, fact("ana", "v1", "LIVES", Verdict.APPROVED, false, null, null), WEEK_2);

        // 2 distinct progress challenges (n1, l1) over 2 enrolment-weeks.
        assertEquals(new BigDecimal("1.00"), group.valueOf(ReportMetric.RESOLUTION_PACE));
    }

    @Test
    @DisplayName("averages only use attempts that informed the value")
    void averagesIgnoreMissingValues() {
        group.addAttempt(ana, fact("ana", "a", "NORMAL", Verdict.NONE, false, "10", "5"), WEEK_1);
        group.addAttempt(ana, fact("ana", "b", "NORMAL", Verdict.NONE, false, "21", null), WEEK_1);
        group.addAttempt(ana, fact("ana", "c", "NORMAL", Verdict.NONE, false, null, "7"), WEEK_1);

        assertEquals(new BigDecimal("15.50"), group.valueOf(ReportMetric.AVG_RESOLUTION_TIME));
        assertEquals(new BigDecimal("12"), group.valueOf(ReportMetric.XP_EARNED));
    }

    @Test
    @DisplayName("metrics this accumulator does not compute return null")
    void unsupportedMetricIsNull() {
        assertNull(group.valueOf(ReportMetric.RISK_DISTRIBUTION));
        assertNull(group.valueOf(ReportMetric.SURVEY_RESPONSES));
    }
}

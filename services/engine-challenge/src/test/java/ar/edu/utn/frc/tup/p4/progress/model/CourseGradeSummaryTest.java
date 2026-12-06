package ar.edu.utn.frc.tup.p4.progress.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeSummary.ChallengeAggregationInput;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeSummaryStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CourseGradeSummaryTest {

    private final UUID courseId = UUID.randomUUID();
    private final Instant now = Instant.now();

    @Test
    @DisplayName("Empty student list produces NO_DATA summary with null scores and zero counters")
    void emptyStudentsProducesNoData() {
        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId,
                CourseGradeRule.AVERAGE_MANDATORY,
                60,
                List.of(),
                List.of(),
                now);

        assertThat(response.status()).isEqualTo(CourseGradeSummaryStatus.NO_DATA);
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.generatedAt()).isEqualTo(now);
        assertThat(response.students().total()).isZero();
        assertThat(response.students().approved()).isZero();
        assertThat(response.students().failed()).isZero();
        assertThat(response.students().inProgress()).isZero();
        assertThat(response.students().notStarted()).isZero();
        assertThat(response.students().pendingCorrectionAttempts()).isZero();
        assertThat(response.finalScore().average()).isNull();
        assertThat(response.finalScore().median()).isNull();
        assertThat(response.finalScore().distribution().range0To19()).isZero();
        assertThat(response.challenges()).isEmpty();
    }

    @Test
    @DisplayName("Students all in NOT_STARTED produce AVAILABLE with null scores and notStarted = total")
    void allNotStartedProducesAvailableWithNullScores() {
        CourseGrade g1 = new CourseGrade(null, CourseGradeStatus.NOT_STARTED, 2, 0, 1, 0, 0);
        CourseGrade g2 = new CourseGrade(null, CourseGradeStatus.NOT_STARTED, 2, 0, 1, 0, 0);

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId,
                CourseGradeRule.AVERAGE_MANDATORY,
                60,
                List.of(g1, g2),
                List.of(),
                now);

        assertThat(response.status()).isEqualTo(CourseGradeSummaryStatus.AVAILABLE);
        assertThat(response.students().total()).isEqualTo(2);
        assertThat(response.students().notStarted()).isEqualTo(2);
        assertThat(response.students().approved()).isZero();
        assertThat(response.students().failed()).isZero();
        assertThat(response.students().inProgress()).isZero();
        assertThat(response.finalScore().average()).isNull();
        assertThat(response.finalScore().median()).isNull();
    }

    @Test
    @DisplayName("Calculates average, median and distribution excluding NOT_STARTED (null scores)")
    void calculatesAverageMedianAndDistribution() {
        CourseGrade g1 = new CourseGrade(new BigDecimal("15.00"), CourseGradeStatus.FAILED, 2, 0, 1, 0, 0);
        CourseGrade g2 = new CourseGrade(new BigDecimal("35.00"), CourseGradeStatus.FAILED, 2, 0, 1, 0, 0);
        CourseGrade g3 = new CourseGrade(new BigDecimal("55.00"), CourseGradeStatus.FAILED, 2, 0, 1, 0, 1);
        CourseGrade g4 = new CourseGrade(new BigDecimal("70.00"), CourseGradeStatus.APPROVED, 2, 1, 1, 1, 0);
        CourseGrade g5 = new CourseGrade(new BigDecimal("90.00"), CourseGradeStatus.APPROVED, 2, 2, 1, 1, 0);
        CourseGrade gNotStarted = new CourseGrade(null, CourseGradeStatus.NOT_STARTED, 2, 0, 1, 0, 0);

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId,
                CourseGradeRule.AVERAGE_MANDATORY,
                60,
                List.of(g1, g2, g3, g4, g5, gNotStarted),
                List.of(),
                now);

        assertThat(response.students().total()).isEqualTo(6);
        assertThat(response.students().approved()).isEqualTo(2);
        assertThat(response.students().failed()).isEqualTo(3);
        assertThat(response.students().notStarted()).isEqualTo(1);
        assertThat(response.students().pendingCorrectionAttempts()).isEqualTo(1);

        // Average of 15 + 35 + 55 + 70 + 90 = 265 / 5 = 53.00
        assertThat(response.finalScore().average()).isEqualByComparingTo("53.00");
        // Median of [15, 35, 55, 70, 90] (odd length 5) = 55.00
        assertThat(response.finalScore().median()).isEqualByComparingTo("55.00");

        assertThat(response.finalScore().distribution().range0To19()).isEqualTo(1);
        assertThat(response.finalScore().distribution().range20To39()).isEqualTo(1);
        assertThat(response.finalScore().distribution().range40To59()).isEqualTo(1);
        assertThat(response.finalScore().distribution().range60To79()).isEqualTo(1);
        assertThat(response.finalScore().distribution().range80To100()).isEqualTo(1);
    }

    @Test
    @DisplayName("Even number of scores averages the two middle values for median")
    void calculatesEvenMedian() {
        CourseGrade g1 = new CourseGrade(new BigDecimal("60.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0);
        CourseGrade g2 = new CourseGrade(new BigDecimal("80.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0);

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId,
                CourseGradeRule.AVERAGE_ALL,
                60,
                List.of(g1, g2),
                List.of(),
                now);

        assertThat(response.finalScore().median()).isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("Challenge metrics aggregate approval rate, attempts, resolution time, annulments and late submissions")
    void calculatesChallengeMetrics() {
        UUID challengeId = UUID.randomUUID();
        UUID attempt1Id = UUID.randomUUID();
        UUID attempt2Id = UUID.randomUUID();

        Map<UUID, Long> durations = Map.of(
                attempt1Id, 600L,
                attempt2Id, 400L);

        ChallengeGrade cgStudent1 = new ChallengeGrade(
                challengeId, true, new BigDecimal("80.00"), new BigDecimal("80.00"),
                attempt1Id, AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED,
                1, 1, false, false, 100);

        ChallengeGrade cgStudent2 = new ChallengeGrade(
                challengeId, true, new BigDecimal("40.00"), new BigDecimal("40.00"),
                attempt2Id, AcademicResultStatus.FAILED, ChallengeProgressStatus.FAILED,
                2, 0, false, true, 100);

        ChallengeGrade cgStudent3 = new ChallengeGrade(
                challengeId, true, null, null,
                null, null, ChallengeProgressStatus.IN_PROGRESS,
                1, 1, true, false, 100);

        ChallengeGrade cgStudentNotStarted = new ChallengeGrade(
                challengeId, true, null, null,
                null, null, ChallengeProgressStatus.NOT_STARTED,
                0, 2, false, false, 100);

        ChallengeAggregationInput input = new ChallengeAggregationInput(
                challengeId,
                "Binary Trees",
                true,
                List.of(cgStudent1, cgStudent2, cgStudent3, cgStudentNotStarted),
                durations,
                1);

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId,
                CourseGradeRule.AVERAGE_MANDATORY,
                60,
                List.of(new CourseGrade(new BigDecimal("70.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0)),
                List.of(input),
                now);

        assertThat(response.challenges()).singleElement().satisfies(c -> {
            assertThat(c.challengeId()).isEqualTo(challengeId);
            assertThat(c.title()).isEqualTo("Binary Trees");
            assertThat(c.mandatory()).isTrue();
            // 3 active students (1 passed, 1 failed, 1 in progress). 1/3 = 33.33%
            assertThat(c.approvalRatePct()).isEqualByComparingTo("33.33");
            // attemptsUsed: (1 + 2 + 1) / 3 = 4 / 3 = 1.33
            assertThat(c.averageAttempts()).isEqualByComparingTo("1.33");
            // average resolution: (600 + 400) / 2 = 500
            assertThat(c.avgResolutionSeconds()).isEqualTo(500L);
            assertThat(c.lateSubmissions()).isEqualTo(1);
            assertThat(c.pendingCorrection()).isEqualTo(1);
            // only countsTowardBudget=true CANCELLED attempt is counted (1)
            assertThat(c.annulledAttempts()).isEqualTo(1);
        });
    }

    private static ChallengeGrade cell(UUID challengeId, AcademicResultStatus verdict, ChallengeProgressStatus status,
            boolean pendingCorrection) {
        return new ChallengeGrade(challengeId, true, null, null, null, verdict, status, 1, 1, pendingCorrection,
                false, 100);
    }

    @Test
    @DisplayName("Per-challenge counts follow the cell rules of the grades table")
    void perChallengeCountsMatchCellRules() {
        UUID challengeId = UUID.randomUUID();
        List<ChallengeGrade> cells = List.of(
                cell(challengeId, AcademicResultStatus.PASSED, ChallengeProgressStatus.IN_PROGRESS, false),
                cell(challengeId, null, ChallengeProgressStatus.COMPLETED, false),
                cell(challengeId, AcademicResultStatus.FAILED, ChallengeProgressStatus.IN_PROGRESS, false),
                cell(challengeId, null, ChallengeProgressStatus.FAILED, false),
                cell(challengeId, AcademicResultStatus.PASSED, ChallengeProgressStatus.FAILED, false),
                cell(challengeId, null, ChallengeProgressStatus.IN_PROGRESS, true),
                cell(challengeId, null, ChallengeProgressStatus.NOT_STARTED, false));

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60,
                List.of(new CourseGrade(new BigDecimal("70.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0)),
                List.of(new ChallengeAggregationInput(challengeId, "T", true, cells, Map.of(), 0)), now);

        assertThat(response.challenges()).singleElement().satisfies(c -> {
            assertThat(c.passed()).isEqualTo(3);
            assertThat(c.failed()).isEqualTo(2);
            assertThat(c.pendingCorrection()).isEqualTo(1);
            assertThat(c.submitted()).isEqualTo(6);
        });
    }

    @Test
    @DisplayName("Submitted counts each student once even when a passed or failed student has a pending retry")
    void submittedDoesNotDoubleCountStudentsWithPendingRetry() {
        UUID challengeId = UUID.randomUUID();
        List<ChallengeGrade> cells = List.of(
                cell(challengeId, AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, true),
                cell(challengeId, AcademicResultStatus.FAILED, ChallengeProgressStatus.IN_PROGRESS, true),
                cell(challengeId, null, ChallengeProgressStatus.IN_PROGRESS, true),
                cell(challengeId, null, ChallengeProgressStatus.IN_PROGRESS, false),
                cell(challengeId, null, ChallengeProgressStatus.NOT_STARTED, false));

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60,
                List.of(new CourseGrade(new BigDecimal("70.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0)),
                List.of(new ChallengeAggregationInput(challengeId, "T", true, cells, Map.of(), 0)), now);

        assertThat(response.challenges()).singleElement().satisfies(c -> {
            assertThat(c.passed()).isEqualTo(1);
            assertThat(c.failed()).isEqualTo(1);
            assertThat(c.pendingCorrection()).isEqualTo(3);
            assertThat(c.submitted()).isEqualTo(3);
        });
    }

    @Test
    @DisplayName("The enrolled count adds the students the engine never saw as not started")
    void enrolledCountAddsNotStartedStudents() {
        CourseGrade approved = new CourseGrade(new BigDecimal("80.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0);
        CourseGrade notStarted = new CourseGrade(null, CourseGradeStatus.NOT_STARTED, 1, 0, 1, 0, 0);

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60, List.of(approved, notStarted), List.of(), now, 10);
        CourseGradeSummaryResponse smaller = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60, List.of(approved, notStarted), List.of(), now, 1);
        CourseGradeSummaryResponse empty = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60, List.of(), List.of(), now, 5);

        assertThat(response.students().total()).isEqualTo(10);
        assertThat(response.students().approved()).isEqualTo(1);
        assertThat(response.students().notStarted()).isEqualTo(9);
        assertThat(smaller.students().total()).isEqualTo(2);
        assertThat(smaller.students().notStarted()).isEqualTo(1);
        assertThat(empty.students().total()).isEqualTo(5);
        assertThat(empty.students().notStarted()).isEqualTo(5);
    }

    @Test
    @DisplayName("Without an enrolled count the student numbers are the ones of today")
    void withoutEnrolledCountNumbersAreUnchanged() {
        CourseGrade approved = new CourseGrade(new BigDecimal("80.00"), CourseGradeStatus.APPROVED, 1, 1, 1, 1, 0);
        CourseGrade notStarted = new CourseGrade(null, CourseGradeStatus.NOT_STARTED, 1, 0, 1, 0, 0);

        CourseGradeSummaryResponse legacy = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60, List.of(approved, notStarted), List.of(), now);
        CourseGradeSummaryResponse withNull = CourseGradeSummary.calculate(
                courseId, CourseGradeRule.AVERAGE_MANDATORY, 60, List.of(approved, notStarted), List.of(), now, null);

        assertThat(legacy.students()).isEqualTo(withNull.students());
        assertThat(legacy.students().total()).isEqualTo(2);
        assertThat(legacy.students().notStarted()).isEqualTo(1);
    }

    @Test
    @DisplayName("Challenge without attempts has null approvalRatePct, averageAttempts and avgResolutionSeconds")
    void unattemptedChallengeHasNullMetrics() {
        UUID challengeId = UUID.randomUUID();
        ChallengeGrade cgNotStarted = new ChallengeGrade(
                challengeId, false, null, null,
                null, null, ChallengeProgressStatus.NOT_STARTED,
                0, 2, false, false, 100);

        ChallengeAggregationInput input = new ChallengeAggregationInput(
                challengeId, "Sorting", false, List.of(cgNotStarted), Map.of(), 0);

        CourseGradeSummaryResponse response = CourseGradeSummary.calculate(
                courseId,
                CourseGradeRule.AVERAGE_ALL,
                60,
                List.of(new CourseGrade(null, CourseGradeStatus.NOT_STARTED, 1, 0, 0, 0, 0)),
                List.of(input),
                now);

        CourseGradeSummaryChallengeResponse c = response.challenges().getFirst();
        assertThat(c.approvalRatePct()).isNull();
        assertThat(c.averageAttempts()).isNull();
        assertThat(c.avgResolutionSeconds()).isNull();
        assertThat(c.lateSubmissions()).isZero();
        assertThat(c.pendingCorrection()).isZero();
        assertThat(c.annulledAttempts()).isZero();
    }
}

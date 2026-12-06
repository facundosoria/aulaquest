package ar.edu.utn.frc.tup.p4.progress.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pure rules of the course grade total (edge cases of the aggregation and its status). */
class CourseGradeTest {
    private static final int THRESHOLD = 60;

    @Test
    @DisplayName("A student without a started challenge is NOT_STARTED and has no final score")
    void studentWithoutAttemptsIsNotStarted() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, null, ChallengeProgressStatus.NOT_STARTED),
                challenge(false, null, ChallengeProgressStatus.NOT_STARTED)), CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.status()).isEqualTo(CourseGradeStatus.NOT_STARTED);
        assertThat(grade.finalScore()).isNull();
        assertThat(grade.challengesTotal()).isEqualTo(2);
        assertThat(grade.challengesPassed()).isZero();
        assertThat(grade.mandatoryTotal()).isEqualTo(1);
        assertThat(grade.mandatoryPassed()).isZero();
        assertThat(grade.pendingCorrection()).isZero();
    }

    @Test
    @DisplayName("AVERAGE_MANDATORY ignores the optional challenges")
    void averageMandatoryIgnoresOptionalChallenges() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, "80.00", ChallengeProgressStatus.COMPLETED),
                challenge(false, "20.00", ChallengeProgressStatus.COMPLETED)), CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("80.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.APPROVED);
        assertThat(grade.challengesPassed()).isEqualTo(2);
        assertThat(grade.mandatoryPassed()).isEqualTo(1);
    }

    @Test
    @DisplayName("AVERAGE_ALL drags the total down with the optional challenges")
    void averageAllIncludesOptionalChallenges() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, "80.00", ChallengeProgressStatus.COMPLETED),
                challenge(false, "20.00", ChallengeProgressStatus.COMPLETED)), CourseGradeRule.AVERAGE_ALL, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("50.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.FAILED);
    }

    @Test
    @DisplayName("The average rounds half up to two decimals")
    void averageRoundsHalfUp() {
        CourseGrade repeated = CourseGrade.calculate(List.of(
                challenge(true, "85.00", ChallengeProgressStatus.COMPLETED),
                challenge(true, "80.50", ChallengeProgressStatus.COMPLETED),
                challenge(true, "76.50", ChallengeProgressStatus.COMPLETED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);
        CourseGrade half = CourseGrade.calculate(List.of(
                challenge(true, "60.01", ChallengeProgressStatus.COMPLETED),
                challenge(true, "60.02", ChallengeProgressStatus.COMPLETED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(repeated.finalScore()).isEqualByComparingTo("80.67");
        assertThat(half.finalScore()).isEqualByComparingTo("60.02");
    }

    @Test
    @DisplayName("Reaching exactly the threshold approves")
    void exactlyAtTheThresholdApproves() {
        CourseGrade grade = CourseGrade.calculate(
                List.of(challenge(true, "60.00", ChallengeProgressStatus.COMPLETED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.status()).isEqualTo(CourseGradeStatus.APPROVED);
    }

    @Test
    @DisplayName("A counted challenge still open keeps the grade IN_PROGRESS even above the threshold")
    void openCountedChallengeKeepsInProgress() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, null, ChallengeProgressStatus.IN_PROGRESS),
                challenge(false, "95.00", ChallengeProgressStatus.COMPLETED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isNull();
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("A pending correction keeps the grade IN_PROGRESS even with every challenge resolved")
    void pendingCorrectionKeepsInProgress() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, "90.00", ChallengeProgressStatus.COMPLETED),
                new ChallengeGrade(UUID.randomUUID(), false, null, null, null, null,
                        ChallengeProgressStatus.NOT_STARTED, 1, 0, true, false, ChallengeGrade.DEFAULT_MAX_SCORE)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("90.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
        assertThat(grade.pendingCorrection()).isEqualTo(1);
    }

    @Test
    @DisplayName("Every counted challenge resolved below the threshold fails")
    void resolvedBelowThresholdFails() {
        CourseGrade grade = CourseGrade.calculate(
                List.of(challenge(true, "40.00", ChallengeProgressStatus.FAILED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("40.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.FAILED);
    }

    @Test
    @DisplayName("A resolved challenge without a counted score fails with no final score")
    void resolvedWithoutScoreFails() {
        CourseGrade grade = CourseGrade.calculate(
                List.of(challenge(true, null, ChallengeProgressStatus.FAILED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isNull();
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.FAILED);
    }

    @Test
    @DisplayName("A challenge with an unknown mandatory flag is excluded from the mandatory average")
    void unknownMandatoryChallengesAreExcluded() {
        CourseGrade grade = CourseGrade.calculate(
                List.of(challenge(null, "90.00", ChallengeProgressStatus.COMPLETED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isNull();
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
        assertThat(grade.mandatoryTotal()).isZero();
        assertThat(grade.challengesPassed()).isEqualTo(1);
    }

    @Test
    @DisplayName("Unknown obligatoriness prevents a final outcome despite resolved mandatory challenges")
    void unknownObligatorinessKeepsTheGradeInProgress() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, "70.00", ChallengeProgressStatus.COMPLETED),
                challenge(null, null, ChallengeProgressStatus.NOT_STARTED)),
                CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("70.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
        assertThat(grade.mandatoryTotal()).isEqualTo(1);
    }

    @Test
    @DisplayName("An unknown mandatory flag counts as optional in the totals")
    void unknownMandatoryFlagCountsAsOptional() {
        CourseGrade grade = CourseGrade.calculate(List.of(
                challenge(true, "70.00", ChallengeProgressStatus.COMPLETED),
                challenge(null, "70.00", ChallengeProgressStatus.COMPLETED)),
                CourseGradeRule.AVERAGE_ALL, THRESHOLD);

        assertThat(grade.mandatoryTotal()).isEqualTo(1);
        assertThat(grade.mandatoryPassed()).isEqualTo(1);
        assertThat(grade.finalScore()).isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("An empty course is NOT_STARTED without counters")
    void emptyCourseIsNotStarted() {
        CourseGrade grade = CourseGrade.calculate(List.of(), CourseGradeRule.AVERAGE_ALL, THRESHOLD);

        assertThat(grade.status()).isEqualTo(CourseGradeStatus.NOT_STARTED);
        assertThat(grade.finalScore()).isNull();
        assertThat(grade.challengesTotal()).isZero();
    }

    @Test
    @DisplayName("An out of range threshold is rejected")
    void outOfRangeThresholdIsRejected() {
        List<ChallengeGrade> challenges = List.of(challenge(true, "70.00", ChallengeProgressStatus.COMPLETED));

        assertThatThrownBy(() -> CourseGrade.calculate(challenges, CourseGradeRule.AVERAGE_ALL, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CourseGrade.calculate(challenges, CourseGradeRule.AVERAGE_ALL, 101))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A challenge grade rejects missing identity, missing status and negative counters")
    void challengeGradeRejectsInvalidValues() {
        assertThatThrownBy(() -> new ChallengeGrade(null, true, null, null, null, null,
                ChallengeProgressStatus.NOT_STARTED, 0, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChallengeGrade(UUID.randomUUID(), true, null, null, null, null,
                null, 0, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ChallengeGrade(UUID.randomUUID(), true, null, null, null, null,
                ChallengeProgressStatus.NOT_STARTED, -1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChallengeGrade(UUID.randomUUID(), true, null, null, null, null,
                ChallengeProgressStatus.NOT_STARTED, 1, -1, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A perfect score on a 10-point scale approves against a 0 to 100 threshold")
    void perfectScoreOnSmallScaleApproves() {
        CourseGrade grade = CourseGrade.calculate(
                List.of(scaled("10.00", 10), scaled("10.00", 10)), CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("100.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.APPROVED);
    }

    @Test
    @DisplayName("Challenges on different scales are averaged as percentages")
    void mixedScalesAreAveragedAsPercentages() {
        CourseGrade grade = CourseGrade.calculate(
                List.of(scaled("200.00", 1000), scaled("0.00", 10)), CourseGradeRule.AVERAGE_MANDATORY, THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("10.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.FAILED);
    }

    @Test
    @DisplayName("A challenge grade rejects a non positive scale")
    void challengeGradeRejectsNonPositiveScale() {
        assertThatThrownBy(() -> scaled("1.00", 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Unresolved or in-progress unscored challenges are excluded from the average while the course is in progress")
    void unresolvedOrInProgressUnscoredChallengesAreExcludedFromAverageWhileInProgress() {
        // Reproduces QA Line 73: average of 69.30 with 3 not-started challenges and 1 in-progress unscored challenge.
        // The average must be computed exclusively over completed scored challenges (69.30),
        // without dragging the score to 0, while status remains IN_PROGRESS because mandatory work is open.
        ChallengeGrade completedScored = challenge(true, "69.30", ChallengeProgressStatus.COMPLETED);
        ChallengeGrade notStarted1 = challenge(true, null, ChallengeProgressStatus.NOT_STARTED);
        ChallengeGrade notStarted2 = challenge(true, null, ChallengeProgressStatus.NOT_STARTED);
        ChallengeGrade notStarted3 = challenge(true, null, ChallengeProgressStatus.NOT_STARTED);
        ChallengeGrade inProgressUnscored = challenge(true, null, ChallengeProgressStatus.IN_PROGRESS);

        CourseGrade grade = CourseGrade.calculate(
                List.of(completedScored, notStarted1, notStarted2, notStarted3, inProgressUnscored),
                CourseGradeRule.AVERAGE_MANDATORY,
                THRESHOLD);

        assertThat(grade.finalScore()).isEqualByComparingTo("69.30");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
        assertThat(grade.challengesTotal()).isEqualTo(5);
        assertThat(grade.challengesPassed()).isEqualTo(1);
        assertThat(grade.mandatoryTotal()).isEqualTo(5);
        assertThat(grade.mandatoryPassed()).isEqualTo(1);
    }

    private static ChallengeGrade scaled(String countedScore, int maxScore) {
        BigDecimal score = new BigDecimal(countedScore);
        return new ChallengeGrade(UUID.randomUUID(), true, score, score, UUID.randomUUID(),
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, maxScore);
    }

    private static ChallengeGrade challenge(
            Boolean mandatory, String countedScore, ChallengeProgressStatus status) {
        BigDecimal score = countedScore == null ? null : new BigDecimal(countedScore);
        return new ChallengeGrade(
                UUID.randomUUID(),
                mandatory,
                score,
                score,
                score == null ? null : UUID.randomUUID(),
                score == null ? null : AcademicResultStatus.PASSED,
                status,
                1,
                0,
                false,
                false,
                ChallengeGrade.DEFAULT_MAX_SCORE);
    }
}

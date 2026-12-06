package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests covering invariants, predicates and validation in {@link ChallengeGrade}.
 */
class ChallengeGradeTest {

    private final UUID challengeId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();

    @Test
    @DisplayName("ChallengeGrade rejects null challengeId, null status or negative counters")
    void validatesInvariants() {
        assertThatThrownBy(() -> new ChallengeGrade(
                null, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("challengeId is required");

        assertThatThrownBy(() -> new ChallengeGrade(
                challengeId, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, null, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("status is required");

        assertThatThrownBy(() -> new ChallengeGrade(
                challengeId, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, -1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("attempt counters cannot be negative");

        assertThatThrownBy(() -> new ChallengeGrade(
                challengeId, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, -1, false, false, ChallengeGrade.DEFAULT_MAX_SCORE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("attempt counters cannot be negative");
    }

    @Test
    @DisplayName("passed predicate returns true only when status is COMPLETED")
    void passedEvaluatesStatus() {
        ChallengeGrade completed = new ChallengeGrade(
                challengeId, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(completed.passed()).isTrue();

        ChallengeGrade inProgress = new ChallengeGrade(
                challengeId, true, null, null, null,
                null, ChallengeProgressStatus.IN_PROGRESS, 1, 1, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(inProgress.passed()).isFalse();

        ChallengeGrade failed = new ChallengeGrade(
                challengeId, true, BigDecimal.ONE, BigDecimal.ONE, attemptId,
                AcademicResultStatus.FAILED, ChallengeProgressStatus.FAILED, 2, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(failed.passed()).isFalse();
    }

    @Test
    @DisplayName("open predicate returns true for NOT_STARTED or IN_PROGRESS")
    void openEvaluatesStatus() {
        ChallengeGrade notStarted = new ChallengeGrade(
                challengeId, null, null, null, null,
                null, ChallengeProgressStatus.NOT_STARTED, 0, 2, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(notStarted.open()).isTrue();

        ChallengeGrade inProgress = new ChallengeGrade(
                challengeId, true, null, null, null,
                null, ChallengeProgressStatus.IN_PROGRESS, 1, 1, true, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(inProgress.open()).isTrue();

        ChallengeGrade completed = new ChallengeGrade(
                challengeId, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(completed.open()).isFalse();
    }

    @Test
    @DisplayName("mandatoryChallenge returns true only when mandatory is explicitly TRUE")
    void mandatoryChallengeEvaluatesBooleanFlag() {
        ChallengeGrade mandatory = new ChallengeGrade(
                challengeId, true, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(mandatory.mandatoryChallenge()).isTrue();

        ChallengeGrade optional = new ChallengeGrade(
                challengeId, false, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(optional.mandatoryChallenge()).isFalse();

        ChallengeGrade nullMandatory = new ChallengeGrade(
                challengeId, null, BigDecimal.TEN, BigDecimal.TEN, attemptId,
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, 1, 0, false, false, ChallengeGrade.DEFAULT_MAX_SCORE);
        assertThat(nullMandatory.mandatoryChallenge()).isFalse();
    }
}

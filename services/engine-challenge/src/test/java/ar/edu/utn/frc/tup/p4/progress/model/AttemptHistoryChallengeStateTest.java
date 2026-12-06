package ar.edu.utn.frc.tup.p4.progress.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link AttemptHistoryChallengeState}. */
class AttemptHistoryChallengeStateTest {

    private static final UUID CHALLENGE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void evaluateFollowsPriorityOrder() {
        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                AcademicResultStatus.PASSED, ChallengeProgressStatus.COMPLETED, true)))
                .isEqualTo(AttemptHistoryChallengeState.PENDING_CORRECTION);

        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                AcademicResultStatus.PASSED, ChallengeProgressStatus.IN_PROGRESS, false)))
                .isEqualTo(AttemptHistoryChallengeState.PASSED);

        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                null, ChallengeProgressStatus.COMPLETED, false)))
                .isEqualTo(AttemptHistoryChallengeState.PASSED);

        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                AcademicResultStatus.FAILED, ChallengeProgressStatus.IN_PROGRESS, false)))
                .isEqualTo(AttemptHistoryChallengeState.FAILED);

        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                null, ChallengeProgressStatus.FAILED, false)))
                .isEqualTo(AttemptHistoryChallengeState.FAILED);

        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                null, ChallengeProgressStatus.IN_PROGRESS, false)))
                .isEqualTo(AttemptHistoryChallengeState.IN_PROGRESS);

        assertThat(AttemptHistoryChallengeState.evaluate(grade(
                null, ChallengeProgressStatus.NOT_STARTED, false)))
                .isEqualTo(AttemptHistoryChallengeState.NOT_STARTED);
    }

    @Test
    void wireValuesAndFilterMatchingBehaveConsistently() {
        assertThat(AttemptHistoryChallengeState.PASSED.wireValue()).isEqualTo("passed");
        assertThat(AttemptHistoryChallengeState.FAILED.wireValue()).isEqualTo("failed");
        assertThat(AttemptHistoryChallengeState.PENDING_CORRECTION.wireValue()).isEqualTo("pendingCorrection");
        assertThat(AttemptHistoryChallengeState.IN_PROGRESS.wireValue()).isEqualTo("inProgress");
        assertThat(AttemptHistoryChallengeState.NOT_STARTED.wireValue()).isEqualTo("notStarted");

        assertThat(AttemptHistoryChallengeState.NOT_STARTED.matches(null)).isTrue();
        assertThat(AttemptHistoryChallengeState.PASSED.matches(AttemptHistoryFilterState.PASSED)).isTrue();
        assertThat(AttemptHistoryChallengeState.PASSED.matches(AttemptHistoryFilterState.FAILED)).isFalse();
        assertThat(AttemptHistoryChallengeState.FAILED.matches(AttemptHistoryFilterState.FAILED)).isTrue();
        assertThat(AttemptHistoryChallengeState.PENDING_CORRECTION.matches(
                AttemptHistoryFilterState.PENDING_CORRECTION)).isTrue();
        assertThat(AttemptHistoryChallengeState.IN_PROGRESS.matches(AttemptHistoryFilterState.IN_PROGRESS)).isTrue();
    }

    private static ChallengeGrade grade(AcademicResultStatus verdict, ChallengeProgressStatus status,
            boolean pendingCorrection) {
        return new ChallengeGrade(CHALLENGE_ID, true, BigDecimal.TEN, BigDecimal.TEN, null,
                verdict, status, 1, 1, pendingCorrection, false, ChallengeGrade.DEFAULT_MAX_SCORE);
    }
}

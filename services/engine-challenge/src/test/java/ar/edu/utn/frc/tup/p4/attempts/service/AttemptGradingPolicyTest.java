package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests for pure score rounding and academic verdict evaluation policies. */
class AttemptGradingPolicyTest {

    @Test
    void roundsNullScoreToZero() {
        assertThat(AttemptGradingPolicy.roundedScore(null, null)).isEqualTo(BigDecimal.ZERO);
        assertThat(AttemptGradingPolicy.roundedScore(null, ScoreRounding.HALF_UP)).isEqualTo(BigDecimal.ZERO);
    }

    @Test
    void roundsScoresWithDefaultHalfUp() {
        assertThat(AttemptGradingPolicy.roundedScore(new BigDecimal("59.4"), null)).isEqualByComparingTo("59");
        assertThat(AttemptGradingPolicy.roundedScore(new BigDecimal("59.5"), null)).isEqualByComparingTo("60");
    }

    @Test
    void roundsScoresWithConfiguredModes() {
        BigDecimal score = new BigDecimal("75.6");
        assertThat(AttemptGradingPolicy.roundedScore(score, ScoreRounding.HALF_UP)).isEqualByComparingTo("76");
        assertThat(AttemptGradingPolicy.roundedScore(score, ScoreRounding.DOWN)).isEqualByComparingTo("75");
        assertThat(AttemptGradingPolicy.roundedScore(score, ScoreRounding.NONE)).isEqualByComparingTo("75.6");
        assertThat(AttemptGradingPolicy.roundedScore(score, null)).isEqualByComparingTo("76");
    }

    @Test
    void meetsDefaultMinimumAfterRounding() {
        assertThat(AttemptGradingPolicy.verdict(
                AttemptGradingPolicy.roundedScore(new BigDecimal("59.50"), null), null))
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(AttemptGradingPolicy.verdict(
                AttemptGradingPolicy.roundedScore(new BigDecimal("59.49"), null), null))
                .isEqualTo(AcademicResultStatus.FAILED);
    }

    @Test
    void approvesAtAndAboveTheConfiguredMinimum() {
        assertThat(AttemptGradingPolicy.verdict(new BigDecimal("6.00"), 6))
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(AttemptGradingPolicy.verdict(new BigDecimal("6.01"), 6))
                .isEqualTo(AcademicResultStatus.PASSED);
        assertThat(AttemptGradingPolicy.verdict(new BigDecimal("5.99"), 6))
                .isEqualTo(AcademicResultStatus.FAILED);
    }
}

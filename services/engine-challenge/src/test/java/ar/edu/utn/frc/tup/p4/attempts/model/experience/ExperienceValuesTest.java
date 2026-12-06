package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Focused checks of the experience value types. */
class ExperienceValuesTest {

    @Test
    void percentKeepsItsScaleAndRejectsValuesOutsideTheScale() {
        assertThat(Percent.of(new BigDecimal("88.5")).value()).isEqualByComparingTo("88.5");
        assertThat(Percent.of(BigDecimal.ZERO)).isEqualTo(Percent.ZERO);
        assertThat(Percent.of(new BigDecimal("100"))).isEqualTo(Percent.HUNDRED);
        assertThat(Percent.HUNDRED.isTop()).isTrue();
        assertThat(Percent.of(new BigDecimal("99.99")).isTop()).isFalse();
        assertThatThrownBy(() -> Percent.of(new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Percent.of(new BigDecimal("100.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Percent.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void percentClampsAnyAmountToTheScale() {
        assertThat(Percent.clamped(new BigDecimal("500"))).isEqualTo(Percent.HUNDRED);
        assertThat(Percent.clamped(new BigDecimal("-5"))).isEqualTo(Percent.ZERO);
        assertThat(Percent.clamped(new BigDecimal("88.5")).value()).isEqualByComparingTo("88.5");
    }

    @Test
    void xpRoundsHalfUpToWholePointsAndNeverRoundsTwice() {
        assertThat(Xp.rounded(new BigDecimal("60.5"))).isEqualTo(Xp.of(61));
        assertThat(Xp.rounded(new BigDecimal("60.49"))).isEqualTo(Xp.of(60));
        assertThat(Xp.rounded(new BigDecimal("2.5"))).isEqualTo(Xp.of(3));
        assertThat(Xp.rounded(new BigDecimal("160.0000"))).isEqualTo(Xp.of(160));
        assertThat(Xp.rounded(new BigDecimal("-40.5"))).isEqualTo(Xp.of(-41));
    }

    @Test
    void xpKeepsTheStepArithmeticVisible() {
        assertThat(Xp.of(200).plus(Xp.of(40))).isEqualTo(Xp.of(240));
        assertThat(Xp.of(240).minus(Xp.of(40))).isEqualTo(Xp.of(200));
        assertThat(Xp.of(199).atMost(Xp.of(180))).isEqualTo(Xp.of(180));
        assertThat(Xp.of(180).atMost(Xp.of(199))).isEqualTo(Xp.of(180));
        assertThat(Xp.ZERO.points()).isZero();
    }

    @Test
    void retryPenaltyPolicyIsValidatedAndHasADisabledState() {
        RetryPenaltyPolicy disabled = RetryPenaltyPolicy.disabled();

        assertThat(disabled.enabled()).isFalse();
        assertThat(disabled.max()).isEqualTo(Percent.ZERO);
        assertThatThrownBy(() -> new RetryPenaltyPolicy(true, null, Percent.ZERO, Percent.ZERO, Percent.ZERO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void penaltyHistoryKeepsCountsAndRejectsNegatives() {
        PenaltyHistory none = PenaltyHistory.none();

        assertThat(none).isEqualTo(new PenaltyHistory(0, 0, 0));
        assertThat(new PenaltyHistory(3, 1, 1).failures()).isEqualTo(3);
        assertThatThrownBy(() -> new PenaltyHistory(-1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PenaltyHistory(0, -1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PenaltyHistory(0, 0, -1)).isInstanceOf(IllegalArgumentException.class);
    }
}

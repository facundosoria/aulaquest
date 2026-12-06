package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Isolated unit test suite for domain boundaries and edge cases in AttemptRewardRules.
 * Covers rounding modes, coins with item effects,
 * and the experience base lookup.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptRewardRulesEdgeCasesTest {

    private AttemptRewardRules rules;

    @BeforeEach
    void setUp() {
        rules = new AttemptRewardRules();
    }

    @ParameterizedTest
    @CsvSource({
            "59.4, HALF_UP, 59",
            "59.5, HALF_UP, 60",
            "58.5, HALF_UP, 59",
            "59.9, DOWN, 59",
            "59.1, DOWN, 59",
            "59.45, NONE, 59.45"
    })
    @DisplayName("roundedScore respects configured ScoreRounding enum mode")
    void roundedScoreRespectsRoundingMode(String rawScore, ScoreRounding rounding, String expected) {
        BigDecimal score = new BigDecimal(rawScore);
        BigDecimal result = rules.roundedScore(score, rounding);

        assertThat(result).isEqualByComparingTo(new BigDecimal(expected));
    }

    @Test
    @DisplayName("roundedScore returns zero when input score is null")
    void roundedScoreReturnsZeroOnNull() {
        assertThat(rules.roundedScore(null, null)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(rules.roundedScore(null, ScoreRounding.DOWN)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("coins awards 0.00 for RECOVERY category even if verdict is PASSED")
    void coinsReturnsZeroForRecoveryCategory() {
        BigDecimal awarded = rules.coins(AcademicResultStatus.PASSED, 100, ChallengeCategory.RECOVERY, List.of());

        assertThat(awarded).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("coins awards 0.00 for LLM category even if verdict is PASSED")
    void coinsReturnsZeroForLlmCategory() {
        BigDecimal awarded = rules.coins(AcademicResultStatus.PASSED, 100, ChallengeCategory.LLM, List.of());

        assertThat(awarded).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("coins awards 0.00 when verdict is FAILED")
    void coinsReturnsZeroWhenFailed() {
        BigDecimal awarded = rules.coins(AcademicResultStatus.FAILED, 100, ChallengeCategory.NORMAL, List.of());

        assertThat(awarded).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("coins applies item effects multiplier accurately")
    void coinsAppliesItemEffectsMultiplier() {
        BigDecimal awarded = rules.coins(
                AcademicResultStatus.PASSED,
                50,
                ChallengeCategory.NORMAL,
                List.of(sampleItem(ItemEffect.BOOST_COINS)));

        assertThat(awarded).isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    @DisplayName("coins uses challenge settings when available over snapshot default")
    void coinsPrefersChallengeSettingsOverSnapshot() {
        ChallengeSettings settings = new ChallengeSettings(
                null, null, null, null, null, null, null, null, null, null,
                75, null, null, null, null, null, null, null, null, null, null, null).normalized();

        BigDecimal awarded = rules.coins(
                AcademicResultStatus.PASSED,
                settings,
                20,
                ChallengeCategory.NORMAL,
                List.of());

        assertThat(awarded).isEqualByComparingTo(new BigDecimal("75.00"));
    }

    @Test
    @DisplayName("difficultyMaximum throws NullPointerException when snapshot parameters is null")
    void difficultyMaximumThrowsWhenParametersIsNull() {
        assertThatThrownBy(() -> rules.difficultyMaximum(
                null,
                ChallengeCategory.NORMAL,
                ChallengeDifficulty.MEDIUM,
                null,
                null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("parameters");
    }
}

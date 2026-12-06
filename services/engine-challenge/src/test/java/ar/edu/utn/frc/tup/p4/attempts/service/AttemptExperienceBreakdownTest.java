package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItem;
import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown.CriterionShare;
import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAdjustment;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceGrade;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceInput;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceEngine;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AttemptExperienceBreakdownTest {

    private static final int PAR_05 = 20;
    private static final Integer NO_AI_SCORE = -1;

    @ParameterizedTest
    @CsvSource({
            "202,  88,  -1, 178",
            "202,  88,  75, 196",
            "202,  88, 100, 201",
            "202, 100, 100, 202",
            "300,  88,  75, 290",
            "  1,  99, 100,   0"
    })
    void reproducesTheDocumentedExamplesAndKeepsTheIdentity(
            int maximum, int score, int aiScore, int expected) {
        ExperienceBreakdown breakdown = breakdown(maximum, score, aiScoreOrNull(aiScore), List.of(), List.of());

        assertThat(breakdown.total()).isEqualTo(expected);
        assertThat(sum(breakdown)).isEqualTo(expected);
    }

    @Test
    void splitsTheAwardAcrossTheRubricShares() {
        List<CriterionShare> shares = List.of(
                new CriterionShare("correctness", new BigDecimal("68.88")),
                new CriterionShare("style", new BigDecimal("6.88")),
                new CriterionShare("complexity", new BigDecimal("6.88")));

        ExperienceBreakdown breakdown = breakdown(202, 88, null, List.of(), shares);

        assertThat(breakdown.rows()).extracting(ExperienceBreakdown.Row::rowId)
                .containsExactly("criterion-correctness", "criterion-style", "criterion-complexity");
        assertThat(breakdown.rows().get(0).xpAwarded()).isEqualByComparingTo("148.36");
        assertThat(sum(breakdown)).isEqualTo(178);
    }

    @Test
    void absorbsTheRoundingResidualInTheLargestShareWithoutLosingAPoint() {
        List<CriterionShare> shares = List.of(
                new CriterionShare("a", BigDecimal.ONE),
                new CriterionShare("b", BigDecimal.ONE),
                new CriterionShare("c", BigDecimal.ONE));

        ExperienceBreakdown breakdown = breakdown(100, 100, null, List.of(), shares);

        assertThat(breakdown.total()).isEqualTo(100);
        assertThat(breakdown.rows()).extracting(ExperienceBreakdown.Row::xpAwarded)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("33.34"), new BigDecimal("33.33"), new BigDecimal("33.33"));
        assertThat(sum(breakdown)).isEqualTo(100);
    }

    @Test
    void reportsOneBaseRowWhenTheCorrectionHasNoRubric() {
        ExperienceBreakdown breakdown = breakdown(202, 88, null, List.of(), List.of());

        assertThat(breakdown.rows()).singleElement().satisfies(row -> {
            assertThat(row.rowId()).isEqualTo(ExperienceBreakdown.BASE_ROW);
            assertThat(row.xpAwarded()).isEqualByComparingTo("178");
        });
    }

    @Test
    void fallsBackToTheBaseRowWhenNoShareHasAWeight() {
        List<CriterionShare> shares = List.of(new CriterionShare("draft", BigDecimal.ZERO));

        ExperienceBreakdown breakdown = breakdown(202, 88, null, List.of(), shares);

        assertThat(breakdown.rows()).singleElement()
                .satisfies(row -> assertThat(row.rowId()).isEqualTo(ExperienceBreakdown.BASE_ROW));
        assertThat(sum(breakdown)).isEqualTo(178);
    }

    @Test
    void publishesTheArtificialIntelligencePenaltyWithItsScore() {
        ExperienceBreakdown breakdown = breakdown(202, 88, 38, List.of(), List.of());

        assertThat(breakdown.total()).isEqualTo(169);
        assertThat(breakdown.modifiers()).singleElement().satisfies(modifier -> {
            assertThat(modifier.type()).isEqualTo(ExperienceBreakdown.AI_ADJUSTMENT);
            assertThat(modifier.aiUsageScore()).isEqualByComparingTo("38");
            assertThat(modifier.bonusXp()).isEqualTo(-9);
        });
        assertThat(sum(breakdown)).isEqualTo(169);
    }

    @Test
    void publishesANeutralArtificialIntelligenceAdjustmentAsZero() {
        ExperienceBreakdown breakdown = breakdown(202, 88, 50, List.of(), List.of());

        assertThat(breakdown.total()).isEqualTo(178);
        assertThat(breakdown.modifiers()).singleElement()
                .satisfies(modifier -> assertThat(modifier.bonusXp()).isZero());
        assertThat(sum(breakdown)).isEqualTo(178);
    }

    @Test
    void publishesTheCapWhenABonusWouldExceedANonPerfectMaximum() {
        ExperienceBreakdown breakdown = breakdown(202, 88, 100, List.of(), List.of());

        assertThat(breakdown.total()).isEqualTo(201);
        assertThat(breakdown.modifiers()).extracting(ExperienceBreakdown.Modifier::type)
                .containsExactly(ExperienceBreakdown.AI_ADJUSTMENT, ExperienceBreakdown.CAP);
        assertThat(breakdown.modifiers().get(0).bonusXp()).isEqualTo(35);
        assertThat(breakdown.modifiers().get(1).bonusXp()).isEqualTo(-12);
        assertThat(sum(breakdown)).isEqualTo(201);
    }

    @Test
    void publishesTheItemBoostWithItsEffectAndFactor() {
        ExperienceBreakdown breakdown = breakdown(202, 50, null, List.of(ItemEffect.BOOST_XP), List.of());

        assertThat(breakdown.total()).isEqualTo(152);
        assertThat(breakdown.modifiers()).singleElement().satisfies(modifier -> {
            assertThat(modifier.type()).isEqualTo(ExperienceBreakdown.ITEM_XP_BOOST);
            assertThat(modifier.effect()).isEqualTo("BOOST_XP");
            assertThat(modifier.multiplier()).isEqualByComparingTo("1.5");
            assertThat(modifier.bonusXp()).isEqualTo(51);
        });
        assertThat(sum(breakdown)).isEqualTo(152);
    }

    @Test
    void publishesTheItemBoostAsZeroWhenTheCapAbsorbsIt() {
        ExperienceBreakdown breakdown = breakdown(202, 88, 100, List.of(ItemEffect.BOOST_XP), List.of());

        assertThat(breakdown.total()).isEqualTo(201);
        assertThat(breakdown.modifiers()).extracting(ExperienceBreakdown.Modifier::type)
                .containsExactly(ExperienceBreakdown.AI_ADJUSTMENT, ExperienceBreakdown.CAP,
                        ExperienceBreakdown.ITEM_XP_BOOST);
        assertThat(breakdown.modifiers().get(2).bonusXp()).isZero();
        assertThat(sum(breakdown)).isEqualTo(201);
    }

    @Test
    void appliesTheSameExperienceMultiplierOnlyOnce() {
        ExperienceBreakdown breakdown = breakdown(202, 50, null,
                List.of(ItemEffect.BOOST_XP, ItemEffect.BOOST_XP), List.of());

        assertThat(breakdown.total()).isEqualTo(152);
        assertThat(breakdown.modifiers()).hasSize(1);
    }

    @Test
    void keepsCoinOnlyItemsOutOfTheBreakdown() {
        ExperienceBreakdown breakdown = breakdown(202, 50, null, List.of(ItemEffect.BOOST_COINS), List.of());

        assertThat(breakdown.total()).isEqualTo(101);
        assertThat(breakdown.modifiers()).isEmpty();
    }

    @Test
    void awardsNothingForAFailedAttempt() {
        ExperienceBreakdown breakdown = ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(AcademicResultStatus.FAILED, ChallengeCategory.NORMAL, false,
                        new BigDecimal("88"), Xp.of(202)),
                new ExperienceAdjustment(null, PAR_05, List.of(), List.of()),
                null, RetryPenaltyPolicy.disabled(), PenaltyHistory.none())).breakdown();

        assertThat(breakdown).isEqualTo(ExperienceBreakdown.none());
    }

    @Test
    void awardsNothingForARecoveryAttempt() {
        ExperienceBreakdown breakdown = ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(AcademicResultStatus.PASSED, ChallengeCategory.RECOVERY, false,
                        new BigDecimal("88"), Xp.of(202)),
                new ExperienceAdjustment(null, PAR_05, List.of(), List.of()),
                null, RetryPenaltyPolicy.disabled(), PenaltyHistory.none())).breakdown();

        assertThat(breakdown).isEqualTo(ExperienceBreakdown.none());
    }

    private ExperienceBreakdown breakdown(int maximum, int score, Integer aiScore,
            List<ItemEffect> effects, List<CriterionShare> shares) {
        return ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(AcademicResultStatus.PASSED, ChallengeCategory.NORMAL, false,
                        BigDecimal.valueOf(score), Xp.of(maximum)),
                new ExperienceAdjustment(aiScore == null ? null : BigDecimal.valueOf(aiScore), PAR_05,
                        effects.stream().map(effect -> effect == null ? null : sampleItem(effect)).toList(),
                        shares),
                null, RetryPenaltyPolicy.disabled(), PenaltyHistory.none())).breakdown();
    }

    private static Integer aiScoreOrNull(int aiScore) {
        return NO_AI_SCORE.equals(aiScore) ? null : aiScore;
    }

    private static int sum(ExperienceBreakdown breakdown) {
        BigDecimal rows = breakdown.rows().stream()
                .map(ExperienceBreakdown.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal modifiers = breakdown.modifiers().stream()
                .map(modifier -> BigDecimal.valueOf(modifier.bonusXp()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return rows.add(modifiers).intValueExact();
    }
}

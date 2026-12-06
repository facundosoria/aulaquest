package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAdjustment;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceGrade;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceInput;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Percent;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The retry penalty step of the experience engine (D1, D2, D9). */
class ExperiencePenaltyTest {

    private static final RetryPenaltyPolicy DEFAULT_POLICY = policy(10, 15, 20, 70);

    @Test
    void theWorkedExampleTakesTheCapInOrderAndTheStreakBoostUsesThePenalizedXp() {
        StreakRewards dailyBoost = new StreakRewards(new StreakCounters(0, 3, 0, 25, 0), List.of());

        ExperienceAward award = award(80, "100", ChallengeCategory.NORMAL, false, null, DEFAULT_POLICY,
                new PenaltyHistory(4, 2, 1), dailyBoost);

        assertThat(award.breakdown().modifiers())
                .extracting(ExperienceBreakdown.Modifier::type, ExperienceBreakdown.Modifier::bonusXp,
                        ExperienceBreakdown.Modifier::occurrences, ExperienceBreakdown.Modifier::penaltyPercent,
                        ExperienceBreakdown.Modifier::capped)
                .containsExactly(
                        tuple(ExperienceBreakdown.RETRY_PENALTY, -32, 4, 40, false),
                        tuple(ExperienceBreakdown.LIFE_LOSS_PENALTY, -24, 2, 30, false),
                        tuple(ExperienceBreakdown.RECOVERY_PENALTY, 0, 1, 0, true),
                        tuple(ExperienceBreakdown.DAILY_STREAK_BOOST, 6, null, null, null));
        assertThat(award.experience()).isEqualTo(Xp.of(30));
        assertThat(explained(award)).isEqualTo(30);
    }

    @ParameterizedTest
    @CsvSource({
            // base, failures, lives, recoveries, expected penalty: the cap reached by retries alone
            "80, 9, 0, 0, -56",
            // two components whose rounded deltas must add up to the global formula: round(33 * 25%) = 8
            "33, 1, 1, 0, -8",
            "55, 1, 0, 1, -17",
            "1,  1, 1, 1, 0"})
    void theComponentsAlwaysAddUpToTheGlobalFormula(int base, int failures, int lives, int recoveries,
            int expected) {
        ExperienceAward award = award(base, "100", ChallengeCategory.NORMAL, false, null, DEFAULT_POLICY,
                new PenaltyHistory(failures, lives, recoveries), null);

        int requested = failures * 10 + lives * 15 + recoveries * 20;
        int global = -new BigDecimal(base).multiply(BigDecimal.valueOf(Math.min(requested, 70)))
                .divide(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).intValue();
        assertThat(penalty(award)).isEqualTo(expected).isEqualTo(global);
        assertThat(award.experience()).isEqualTo(Xp.of(base + expected));
    }

    @Test
    void aFullPenaltyStillPaysTheFixedStreakBonuses() {
        StreakRewards bonus = new StreakRewards(new StreakCounters(1, 0, 0, 0, 0),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 1, 15, 5)));

        ExperienceAward award = award(80, "100", ChallengeCategory.NORMAL, false, null, policy(100, 0, 0, 100),
                new PenaltyHistory(1, 0, 0), bonus);

        assertThat(penalty(award)).isEqualTo(-80);
        assertThat(award.experience()).isEqualTo(Xp.of(15));
    }

    @Test
    void anItemIsAppliedBeforeThePenaltyAndCannotUndoIt() {
        ExperienceAward award = award(200, "90", ChallengeCategory.NORMAL, false, "BOOST_XP", DEFAULT_POLICY,
                new PenaltyHistory(5, 0, 0), null);

        assertThat(award.breakdown().modifiers()).extracting(ExperienceBreakdown.Modifier::type)
                .containsExactly(ExperienceBreakdown.ITEM_XP_BOOST, ExperienceBreakdown.RETRY_PENALTY);
        assertThat(award.experience()).isEqualTo(Xp.of(99));
    }

    @Test
    void aDisabledPolicyANoFactHistoryExamsAndRecoveriesPayNoPenalty() {
        PenaltyHistory history = new PenaltyHistory(3, 1, 1);

        assertThat(award(80, "100", ChallengeCategory.NORMAL, false, null, RetryPenaltyPolicy.disabled(), history,
                null).experience()).isEqualTo(Xp.of(80));
        assertThat(award(80, "100", ChallengeCategory.NORMAL, false, null, DEFAULT_POLICY, PenaltyHistory.none(),
                null).breakdown().modifiers()).isEmpty();
        assertThat(award(80, "100", ChallengeCategory.NORMAL, true, null, DEFAULT_POLICY, history, null)
                .experience()).isEqualTo(Xp.of(80));
        assertThat(award(80, "100", ChallengeCategory.LLM, false, null, DEFAULT_POLICY, history, null)
                .experience()).isEqualTo(Xp.of(80));
        assertThat(award(80, "100", ChallengeCategory.RECOVERY, false, null, DEFAULT_POLICY, history, null)
                .experience()).isEqualTo(Xp.ZERO);
    }

    private static int penalty(ExperienceAward award) {
        return award.breakdown().modifiers().stream()
                .filter(modifier -> modifier.type().endsWith("_PENALTY"))
                .mapToInt(ExperienceBreakdown.Modifier::bonusXp).sum();
    }

    private static int explained(ExperienceAward award) {
        int rows = award.breakdown().rows().stream().mapToInt(row -> row.xpAwarded().intValueExact()).sum();
        return rows + award.breakdown().modifiers().stream().mapToInt(ExperienceBreakdown.Modifier::bonusXp).sum();
    }

    private static RetryPenaltyPolicy policy(int perRetry, int perLife, int perRecovery, int max) {
        return new RetryPenaltyPolicy(true, percent(perRetry), percent(perLife), percent(perRecovery), percent(max));
    }

    private static Percent percent(int value) {
        return Percent.of(BigDecimal.valueOf(value));
    }

    private static ExperienceAward award(int maximum, String score, ChallengeCategory category, boolean exam,
            String items, RetryPenaltyPolicy policy, PenaltyHistory history, StreakRewards streaks) {
        return ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(AcademicResultStatus.PASSED, category, exam, new BigDecimal(score),
                        Xp.of(maximum)),
                new ExperienceAdjustment(null, 0, items == null ? null : sampleItems(items), List.of()),
                streaks, policy, history));
    }
}

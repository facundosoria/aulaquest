package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ModifierDetails;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Applies the streak percentage boosts and fixed bonuses to a frozen award. */
public final class ExperienceStreaks {

    /** One hundred, the percent base of the streak boosts. */
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private ExperienceStreaks() {
    }

    /** Adds every streak modifier to the award.
     * The boosts share one base; fixed bonuses follow in published order.
     * @param award award of the attempt before streaks
     * @param streaks streak context, null when no streak rule applies
     * @return award with the streak modifiers
     */
    public static ExperienceAward apply(ExperienceAward award, StreakRewards streaks) {
        if (streaks == null) {
            return award;
        }
        ExperienceLedger ledger = ExperienceLedger.continuing(award);
        Xp base = award.experience();
        StreakCounters counters = streaks.counters();
        int dailyPercent = counters != null ? counters.dailyBoostPercent() : 0;
        int challengePercent = counters != null ? counters.challengeBoostPercent() : 0;
        if (dailyPercent > 0) {
            ledger.add(ExperienceBreakdown.DAILY_STREAK_BOOST, boost(base, dailyPercent),
                    ModifierDetails.streakBoost(counters.dailyStreakDays(), dailyPercent));
        }
        if (challengePercent > 0) {
            ledger.add(ExperienceBreakdown.CHALLENGE_STREAK_BOOST, boost(base, challengePercent),
                    ModifierDetails.streakBoost(counters.challengeStreakCount(), challengePercent));
        }
        streaks.findClaim(StreakRewards.TYPE_DAILY_GOAL).ifPresent(claim -> ledger.add(
                ExperienceBreakdown.DAILY_GOAL, Xp.of(claim.bonusXp()),
                ModifierDetails.bonus(claim.streakLength(), claim.bonusCoins())));
        streaks.findClaim(StreakRewards.TYPE_DAILY_STREAK).ifPresent(claim -> ledger.add(
                ExperienceBreakdown.DAILY_STREAK, Xp.of(claim.bonusXp()),
                ModifierDetails.bonus(claim.streakLength(), claim.bonusCoins())));
        streaks.findClaim(StreakRewards.TYPE_CHALLENGE_STREAK).ifPresent(claim -> ledger.add(
                ExperienceBreakdown.CHALLENGE_STREAK, Xp.of(claim.bonusXp()),
                ModifierDetails.bonus(claim.streakLength(), claim.bonusCoins())));
        return ledger.award();
    }

    private static Xp boost(Xp base, int percent) {
        if (base.points() <= 0) {
            return Xp.ZERO;
        }
        return Xp.rounded(BigDecimal.valueOf(base.points())
                .multiply(BigDecimal.valueOf(percent))
                .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP));
    }
}

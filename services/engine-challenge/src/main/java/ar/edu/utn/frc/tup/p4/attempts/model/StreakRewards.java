package ar.edu.utn.frc.tup.p4.attempts.model;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Consolidated streak counters, boost percentages and claimed bonuses for an attempt.
 *
 * @param counters snapshot counters and boost percentages
 * @param claims streak bonuses awarded to this attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record StreakRewards(
        StreakCounters counters,
        List<Claim> claims) {

    /** Daily goal claim type matching the student_streak_claim constraint. */
    public static final String TYPE_DAILY_GOAL = "DAILY_GOAL";

    /** Daily streak claim type matching the student_streak_claim constraint. */
    public static final String TYPE_DAILY_STREAK = "DAILY_STREAK";

    /** Challenge streak claim type matching the student_streak_claim constraint. */
    public static final String TYPE_CHALLENGE_STREAK = "CHALLENGE_STREAK";

    /**
     * Enforces non-null counters and an immutable list of claims.
     */
    public StreakRewards {
        Objects.requireNonNull(counters, "counters");
        claims = claims == null ? List.of() : List.copyOf(claims);
    }

    /**
     * Streak bonus snapshot awarded to an attempt.
     *
     * @param type claim type: DAILY_GOAL, DAILY_STREAK, or CHALLENGE_STREAK
     * @param streakLength length of the streak or goal count at claim time
     * @param bonusXp fixed experience bonus
     * @param bonusCoins fixed coin bonus
     */
    public record Claim(String type, int streakLength, int bonusXp, int bonusCoins) {

        /** Enforces required claim type. */
        public Claim {
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Returns an empty rewards instance with zero counters and no claims.
     *
     * @return empty streak rewards
     */
    public static StreakRewards none() {
        return new StreakRewards(new StreakCounters(0, 0, 0, 0, 0), List.of());
    }

    /**
     * Total experience awarded from all claimed fixed bonuses.
     *
     * @return sum of bonus XP
     */
    public int totalBonusXp() {
        return claims.stream().mapToInt(Claim::bonusXp).sum();
    }

    /**
     * Total coins awarded from all claimed fixed bonuses.
     *
     * @return sum of bonus coins
     */
    public int totalBonusCoins() {
        return claims.stream().mapToInt(Claim::bonusCoins).sum();
    }

    /**
     * Finds a claimed bonus by its type.
     *
     * @param type claim type to find
     * @return matching claim if present
     */
    public Optional<Claim> findClaim(String type) {
        return claims.stream().filter(claim -> claim.type().equals(type)).findFirst();
    }
}

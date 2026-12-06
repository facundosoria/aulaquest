package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.services.courseCohort.StreakSettings;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Streak settings a teacher saved for a cohort (issue #244). A cohort without
 * a row answers the defaults, so the row is created on the first save. It has
 * no organization of its own: it is only reached through its cohort, which is
 * looked up within the caller's organization.
 */
@Entity
@Table(name = "course_cohort_streak_settings")
@Getter
@NoArgsConstructor
@SuppressWarnings("PMD.TooManyFields")
public class CourseCohortStreakSettings {

    /** Width of the day rule column. */
    private static final int DAY_RULE_LENGTH = 16;

    /** Cohort the settings belong to; also the primary key. */
    @Id
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** IANA zone that decides the day of a submission. */
    @Column(name = "timezone", nullable = false, length = StreakSettings.MAX_TIMEZONE_LENGTH)
    private String timezone;

    /** Whether the daily goal pays its bonus. */
    @Column(name = "daily_goal_enabled", nullable = false)
    private boolean dailyGoalEnabled;

    /** Distinct challenges passed in a day to reach the goal. */
    @Column(name = "daily_goal_target_challenges", nullable = false)
    private int dailyGoalTargetChallenges;

    /** XP of the daily goal. */
    @Column(name = "daily_goal_bonus_xp", nullable = false)
    private int dailyGoalBonusXp;

    /** Coins of the daily goal. */
    @Column(name = "daily_goal_bonus_coins", nullable = false)
    private int dailyGoalBonusCoins;

    /** Whether the streak of days pays. */
    @Column(name = "daily_streak_enabled", nullable = false)
    private boolean dailyStreakEnabled;

    /** What makes a day count. */
    @Enumerated(EnumType.STRING)
    @Column(name = "daily_streak_day_rule", nullable = false, length = DAY_RULE_LENGTH)
    private StreakDayRule dailyStreakDayRule;

    /** Days in a row before the streak of days pays. */
    @Column(name = "daily_streak_min_days", nullable = false)
    private int dailyStreakMinDays;

    /** XP of each paid day. */
    @Column(name = "daily_streak_bonus_xp", nullable = false)
    private int dailyStreakBonusXp;

    /** Coins of each paid day. */
    @Column(name = "daily_streak_bonus_coins", nullable = false)
    private int dailyStreakBonusCoins;

    /** Days between two boost steps. */
    @Column(name = "daily_streak_boost_every", nullable = false)
    private int dailyStreakBoostEvery;

    /** Boost added on each step of days. */
    @Column(name = "daily_streak_boost_step_percent", nullable = false)
    private int dailyStreakBoostStepPercent;

    /** Highest boost of the streak of days. */
    @Column(name = "daily_streak_boost_max_percent", nullable = false)
    private int dailyStreakBoostMaxPercent;

    /** Whether the streak of challenges pays. */
    @Column(name = "challenge_streak_enabled", nullable = false)
    private boolean challengeStreakEnabled;

    /** Passed challenges in a row before it pays. */
    @Column(name = "challenge_streak_min_challenges", nullable = false)
    private int challengeStreakMinChallenges;

    /** XP of each paid challenge. */
    @Column(name = "challenge_streak_bonus_xp", nullable = false)
    private int challengeStreakBonusXp;

    /** Coins of each paid challenge. */
    @Column(name = "challenge_streak_bonus_coins", nullable = false)
    private int challengeStreakBonusCoins;

    /** Challenges between two boost steps. */
    @Column(name = "challenge_streak_boost_every", nullable = false)
    private int challengeStreakBoostEvery;

    /** Boost added on each step of challenges. */
    @Column(name = "challenge_streak_boost_step_percent", nullable = false)
    private int challengeStreakBoostStepPercent;

    /** Highest boost of the streak of challenges. */
    @Column(name = "challenge_streak_boost_max_percent", nullable = false)
    private int challengeStreakBoostMaxPercent;

    /** Who saved them last; null for a save without a user. */
    @Column(name = "updated_by")
    private UUID updatedBy;

    /** When they were saved last. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * @param cohortId cohort the settings belong to
     */
    public CourseCohortStreakSettings(UUID cohortId) {
        this.courseCohortId = cohortId;
    }

    /**
     * Replaces every value with valid settings.
     *
     * @param settings settings already validated
     * @param user who saves them
     * @param now when they are saved
     */
    public void apply(StreakSettings settings, UUID user, LocalDateTime now) {
        StreakSettings.DailyGoal goal = settings.dailyGoal();
        StreakSettings.DailyStreak days = settings.dailyStreak();
        StreakSettings.ChallengeStreak challenges = settings.challengeStreak();
        timezone = settings.timezone();
        dailyGoalEnabled = goal.enabled();
        dailyGoalTargetChallenges = goal.targetChallenges();
        dailyGoalBonusXp = goal.bonus().xp();
        dailyGoalBonusCoins = goal.bonus().coins();
        dailyStreakEnabled = days.enabled();
        dailyStreakDayRule = days.dayRule();
        dailyStreakMinDays = days.minDays();
        dailyStreakBonusXp = days.bonus().xp();
        dailyStreakBonusCoins = days.bonus().coins();
        dailyStreakBoostEvery = days.boost().every();
        dailyStreakBoostStepPercent = days.boost().stepPercent();
        dailyStreakBoostMaxPercent = days.boost().maxPercent();
        challengeStreakEnabled = challenges.enabled();
        challengeStreakMinChallenges = challenges.minChallenges();
        challengeStreakBonusXp = challenges.bonus().xp();
        challengeStreakBonusCoins = challenges.bonus().coins();
        challengeStreakBoostEvery = challenges.boost().every();
        challengeStreakBoostStepPercent = challenges.boost().stepPercent();
        challengeStreakBoostMaxPercent = challenges.boost().maxPercent();
        updatedBy = user;
        updatedAt = now;
    }

    /**
     * @return the saved settings
     */
    public StreakSettings toSettings() {
        return new StreakSettings(timezone,
                new StreakSettings.DailyGoal(dailyGoalEnabled, dailyGoalTargetChallenges,
                        new StreakSettings.Bonus(dailyGoalBonusXp, dailyGoalBonusCoins)),
                new StreakSettings.DailyStreak(dailyStreakEnabled, dailyStreakDayRule, dailyStreakMinDays,
                        new StreakSettings.Bonus(dailyStreakBonusXp, dailyStreakBonusCoins),
                        new StreakSettings.Boost(dailyStreakBoostEvery, dailyStreakBoostStepPercent,
                                dailyStreakBoostMaxPercent)),
                new StreakSettings.ChallengeStreak(challengeStreakEnabled, challengeStreakMinChallenges,
                        new StreakSettings.Bonus(challengeStreakBonusXp, challengeStreakBonusCoins),
                        new StreakSettings.Boost(challengeStreakBoostEvery, challengeStreakBoostStepPercent,
                                challengeStreakBoostMaxPercent)));
    }
}

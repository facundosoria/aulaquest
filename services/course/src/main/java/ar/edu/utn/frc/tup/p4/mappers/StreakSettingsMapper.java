package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CourseCohortStreakSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.StreakChallengeStreakDto;
import ar.edu.utn.frc.tup.p4.dtos.StreakDailyGoalDto;
import ar.edu.utn.frc.tup.p4.dtos.StreakDailyStreakDto;
import ar.edu.utn.frc.tup.p4.entities.StreakDayRule;
import ar.edu.utn.frc.tup.p4.services.courseCohort.StreakSettings;

/**
 * Maps the streak settings of a cohort to and from their JSON contract. A
 * missing part of a request stays null, so the settings report it as a
 * violation of its own field.
 */
public final class StreakSettingsMapper {

    private StreakSettingsMapper() {
    }

    /**
     * @param settings settings of a cohort
     * @return their JSON contract
     */
    public static CourseCohortStreakSettingsDto toDto(StreakSettings settings) {
        StreakSettings.DailyGoal goal = settings.dailyGoal();
        StreakSettings.DailyStreak days = settings.dailyStreak();
        StreakSettings.ChallengeStreak challenges = settings.challengeStreak();
        return new CourseCohortStreakSettingsDto()
                .timezone(settings.timezone())
                .dailyGoal(new StreakDailyGoalDto()
                        .enabled(goal.enabled())
                        .targetChallenges(goal.targetChallenges())
                        .bonusXp(goal.bonus().xp())
                        .bonusCoins(goal.bonus().coins()))
                .dailyStreak(new StreakDailyStreakDto()
                        .enabled(days.enabled())
                        .dayRule(StreakDailyStreakDto.DayRuleEnum.fromValue(days.dayRule().name()))
                        .minDays(days.minDays())
                        .bonusXp(days.bonus().xp())
                        .bonusCoins(days.bonus().coins())
                        .boostEveryDays(days.boost().every())
                        .boostStepPercent(days.boost().stepPercent())
                        .boostMaxPercent(days.boost().maxPercent()))
                .challengeStreak(new StreakChallengeStreakDto()
                        .enabled(challenges.enabled())
                        .minChallenges(challenges.minChallenges())
                        .bonusXp(challenges.bonus().xp())
                        .bonusCoins(challenges.bonus().coins())
                        .boostEveryChallenges(challenges.boost().every())
                        .boostStepPercent(challenges.boost().stepPercent())
                        .boostMaxPercent(challenges.boost().maxPercent()));
    }

    /**
     * @param dto settings as a request sends them
     * @return the settings, still to be validated
     */
    public static StreakSettings toSettings(CourseCohortStreakSettingsDto dto) {
        StreakDailyGoalDto goal = dto.getDailyGoal();
        StreakDailyStreakDto days = dto.getDailyStreak();
        StreakChallengeStreakDto challenges = dto.getChallengeStreak();
        return new StreakSettings(dto.getTimezone(),
                goal == null ? null : new StreakSettings.DailyGoal(goal.getEnabled(), goal.getTargetChallenges(),
                        new StreakSettings.Bonus(goal.getBonusXp(), goal.getBonusCoins())),
                days == null ? null : new StreakSettings.DailyStreak(days.getEnabled(),
                        days.getDayRule() == null ? null : StreakDayRule.valueOf(days.getDayRule().getValue()),
                        days.getMinDays(),
                        new StreakSettings.Bonus(days.getBonusXp(), days.getBonusCoins()),
                        new StreakSettings.Boost(days.getBoostEveryDays(), days.getBoostStepPercent(),
                                days.getBoostMaxPercent())),
                challenges == null ? null : new StreakSettings.ChallengeStreak(challenges.getEnabled(),
                        challenges.getMinChallenges(),
                        new StreakSettings.Bonus(challenges.getBonusXp(), challenges.getBonusCoins()),
                        new StreakSettings.Boost(challenges.getBoostEveryChallenges(),
                                challenges.getBoostStepPercent(), challenges.getBoostMaxPercent())));
    }
}

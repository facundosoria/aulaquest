/** Courses and Engine contracts after the shared case-converter interceptor. */
export type StreakDayRule = 'ANY_PASSED' | 'DAILY_GOAL';

export interface StreakReward {
  enabled: boolean;
  bonusXp: number;
  bonusCoins: number;
}

export interface DailyGoalSettings extends StreakReward {
  targetChallenges: number;
}

export interface DailyStreakSettings extends StreakReward {
  dayRule: StreakDayRule;
  minDays: number;
  boostEveryDays: number;
  boostStepPercent: number;
  boostMaxPercent: number;
}

export interface ChallengeStreakSettings extends StreakReward {
  minChallenges: number;
  boostEveryChallenges: number;
  boostStepPercent: number;
  boostMaxPercent: number;
}

export interface CohortStreakSettings {
  timezone: string;
  dailyGoal: DailyGoalSettings;
  dailyStreak: DailyStreakSettings;
  challengeStreak: ChallengeStreakSettings;
}

export interface CourseStreakProgress {
  dailyGoal: StreakReward & {
    passedToday: number;
    target: number;
    claimedToday: boolean;
  };
  daily: StreakReward & {
    dayRule: StreakDayRule;
    days: number;
    minDays: number;
    claimedToday: boolean;
    boostPercent: number;
    nextBoostAtDays: number;
  };
  challenges: StreakReward & {
    count: number;
    minChallenges: number;
    boostPercent: number;
    nextBoostAtCount: number;
  };
}

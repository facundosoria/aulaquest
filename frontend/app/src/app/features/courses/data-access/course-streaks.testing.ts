import { CohortStreakSettings, CourseStreakProgress } from './course-streaks.models';

/** Fresh contract examples for tests; never share mutable nested settings between cases. */
export function streakSettingsFixture(): CohortStreakSettings {
  return {
    timezone: 'America/Argentina/Buenos_Aires',
    dailyGoal: { enabled: false, targetChallenges: 3, bonusXp: 50, bonusCoins: 100 },
    dailyStreak: {
      enabled: false,
      dayRule: 'ANY_PASSED',
      minDays: 3,
      bonusXp: 20,
      bonusCoins: 40,
      boostEveryDays: 10,
      boostStepPercent: 5,
      boostMaxPercent: 30,
    },
    challengeStreak: {
      enabled: false,
      minChallenges: 3,
      bonusXp: 5,
      bonusCoins: 10,
      boostEveryChallenges: 5,
      boostStepPercent: 1,
      boostMaxPercent: 20,
    },
  };
}

export function streakProgressFixture(): CourseStreakProgress {
  return {
    dailyGoal: {
      enabled: true,
      passedToday: 2,
      target: 3,
      claimedToday: false,
      bonusXp: 50,
      bonusCoins: 100,
    },
    daily: {
      enabled: true,
      dayRule: 'DAILY_GOAL',
      days: 4,
      minDays: 3,
      claimedToday: false,
      boostPercent: 5,
      nextBoostAtDays: 10,
      bonusXp: 20,
      bonusCoins: 40,
    },
    challenges: {
      enabled: true,
      count: 6,
      minChallenges: 3,
      boostPercent: 1,
      nextBoostAtCount: 10,
      bonusXp: 5,
      bonusCoins: 10,
    },
  };
}

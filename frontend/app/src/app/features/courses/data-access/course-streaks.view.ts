import { PLATFORM_TIME_ZONE } from '../../../core/format';
import { CohortStreakSettings, CourseStreakProgress, StreakReward } from './course-streaks.models';

export const STREAK_GROUPS = ['dailyGoal', 'dailyStreak', 'challengeStreak'] as const;
export const MAX_STREAK_LENGTH = 100;
/**
 * Highest XP or coin bonus. The challenge engine adds up to three bonuses in one attempt and
 * keeps the coins of an attempt in a NUMERIC(10,2) column, so three of these must still fit.
 */
export const MAX_STREAK_REWARD = 10_000_000;
/** Highest XP boost step or ceiling, in percent. */
export const MAX_STREAK_BOOST_PERCENT = 1_000;
export type StreakSettingsGroup = (typeof STREAK_GROUPS)[number];
export type StreakNumericField =
  | 'targetChallenges'
  | 'minDays'
  | 'minChallenges'
  | 'bonusXp'
  | 'bonusCoins'
  | 'boostEveryDays'
  | 'boostEveryChallenges'
  | 'boostStepPercent'
  | 'boostMaxPercent';

export const STREAK_FIELDS: Record<StreakSettingsGroup, readonly StreakNumericField[]> = {
  dailyGoal: ['targetChallenges', 'bonusXp', 'bonusCoins'],
  dailyStreak: [
    'minDays',
    'bonusXp',
    'bonusCoins',
    'boostEveryDays',
    'boostStepPercent',
    'boostMaxPercent',
  ],
  challengeStreak: [
    'minChallenges',
    'bonusXp',
    'bonusCoins',
    'boostEveryChallenges',
    'boostStepPercent',
    'boostMaxPercent',
  ],
};

const POSITIVE_FIELDS: readonly StreakNumericField[] = [
  'targetChallenges',
  'minDays',
  'minChallenges',
  'boostEveryDays',
  'boostEveryChallenges',
];

export function streakFieldMinimum(field: StreakNumericField): number {
  return POSITIVE_FIELDS.includes(field) ? 1 : 0;
}

const REWARD_FIELDS: readonly StreakNumericField[] = ['bonusXp', 'bonusCoins'];

export function streakFieldMaximum(field: StreakNumericField): number {
  if (POSITIVE_FIELDS.includes(field)) return MAX_STREAK_LENGTH;
  return REWARD_FIELDS.includes(field) ? MAX_STREAK_REWARD : MAX_STREAK_BOOST_PERCENT;
}

/** The message of a value above the maximum of its field. */
function maximumErrorKey(field: StreakNumericField): string {
  if (POSITIVE_FIELDS.includes(field)) return 'courses.streaks.validation.maximum';
  return REWARD_FIELDS.includes(field)
    ? 'courses.streaks.validation.maximumReward'
    : 'courses.streaks.validation.maximumPercent';
}

/**
 * Keep empty numeric inputs empty until validation, rather than silently converting them to zero.
 * The time zone is not part of the draft: it is always the one of the platform.
 */
export interface StreakSettingsDraft {
  dayRule: string;
  groups: Record<
    StreakSettingsGroup,
    { enabled: boolean; values: Partial<Record<StreakNumericField, string>> }
  >;
}

export function streakSettingsDraft(settings: CohortStreakSettings): StreakSettingsDraft {
  const groupDraft = (
    group: StreakSettingsGroup,
  ): StreakSettingsDraft['groups'][StreakSettingsGroup] => {
    const source: Partial<Record<StreakNumericField, number>> = settings[group];
    const values: Partial<Record<StreakNumericField, string>> = {};
    for (const field of STREAK_FIELDS[group]) values[field] = String(source[field]);
    return { enabled: settings[group].enabled, values };
  };
  return {
    dayRule: settings.dailyStreak.dayRule,
    groups: {
      dailyGoal: groupDraft('dailyGoal'),
      dailyStreak: groupDraft('dailyStreak'),
      challengeStreak: groupDraft('challengeStreak'),
    },
  };
}

/** Error keys are field paths, matching the camelCase backend validation fields. */
export function streakSettingsErrors(draft: StreakSettingsDraft): Record<string, string> {
  const errors: Record<string, string> = {};
  if (draft.dayRule !== 'ANY_PASSED' && draft.dayRule !== 'DAILY_GOAL') {
    errors['dailyStreak.dayRule'] = 'courses.streaks.validation.dayRule';
  }
  for (const group of STREAK_GROUPS) {
    for (const field of STREAK_FIELDS[group]) {
      const raw = draft.groups[group].values[field] ?? '';
      const normalized = raw.trim();
      const digits = /^\d+$/.test(normalized);
      const number = Number(normalized);
      const minimum = streakFieldMinimum(field);
      // A disabled group keeps a streak length saved above the editable maximum; bonuses and
      // percentages are capped either way, because they are sent and stored all the same.
      const capped = draft.groups[group].enabled || !POSITIVE_FIELDS.includes(field);
      // Checked before the safe-integer rule, so a very long number reads as "too high".
      if (digits && capped && number > streakFieldMaximum(field)) {
        errors[`${group}.${field}`] = maximumErrorKey(field);
      } else if (!digits || !Number.isSafeInteger(number) || number < minimum) {
        errors[`${group}.${field}`] =
          minimum === 1
            ? 'courses.streaks.validation.positive'
            : 'courses.streaks.validation.nonNegative';
      }
    }
  }
  return errors;
}

/**
 * A complete PUT body is produced only after every field, including disabled groups, is valid.
 * The zone is the one of the platform, whatever zone the cohort had saved.
 */
export function streakSettingsPayload(draft: StreakSettingsDraft): CohortStreakSettings | null {
  if (Object.keys(streakSettingsErrors(draft)).length) return null;
  const value = (group: StreakSettingsGroup, field: StreakNumericField): number =>
    Number(draft.groups[group].values[field]);
  const reward = (group: StreakSettingsGroup): StreakReward => ({
    enabled: draft.groups[group].enabled,
    bonusXp: value(group, 'bonusXp'),
    bonusCoins: value(group, 'bonusCoins'),
  });
  return {
    timezone: PLATFORM_TIME_ZONE,
    dailyGoal: { ...reward('dailyGoal'), targetChallenges: value('dailyGoal', 'targetChallenges') },
    dailyStreak: {
      ...reward('dailyStreak'),
      dayRule: draft.dayRule === 'DAILY_GOAL' ? 'DAILY_GOAL' : 'ANY_PASSED',
      minDays: value('dailyStreak', 'minDays'),
      boostEveryDays: value('dailyStreak', 'boostEveryDays'),
      boostStepPercent: value('dailyStreak', 'boostStepPercent'),
      boostMaxPercent: value('dailyStreak', 'boostMaxPercent'),
    },
    challengeStreak: {
      ...reward('challengeStreak'),
      minChallenges: value('challengeStreak', 'minChallenges'),
      boostEveryChallenges: value('challengeStreak', 'boostEveryChallenges'),
      boostStepPercent: value('challengeStreak', 'boostStepPercent'),
      boostMaxPercent: value('challengeStreak', 'boostMaxPercent'),
    },
  };
}

export interface StreakProgressBlock {
  kind: 'dailyGoal' | 'daily' | 'challenges';
  count: number;
  target: number;
  claimedToday: boolean | null;
  dayRule: string | null;
  boostPercent: number | null;
  nextBoostAt: number | null;
  bonusXp: number;
  bonusCoins: number;
}

/** Engine streaks are separate from Roadmap's currentStreak/maxStreak. */
export function courseStreakBlocks(
  progress: CourseStreakProgress | undefined,
): StreakProgressBlock[] {
  if (!progress) return [];
  const blocks: StreakProgressBlock[] = [];
  if (progress.dailyGoal.enabled) {
    const goal = progress.dailyGoal;
    blocks.push({
      kind: 'dailyGoal',
      count: goal.passedToday,
      target: goal.target,
      claimedToday: goal.claimedToday,
      dayRule: null,
      boostPercent: null,
      nextBoostAt: null,
      bonusXp: goal.bonusXp,
      bonusCoins: goal.bonusCoins,
    });
  }
  if (progress.daily.enabled) {
    const daily = progress.daily;
    blocks.push({
      kind: 'daily',
      count: daily.days,
      target: daily.minDays,
      claimedToday: daily.claimedToday,
      dayRule: daily.dayRule,
      boostPercent: daily.boostPercent,
      nextBoostAt: daily.nextBoostAtDays > 0 ? daily.nextBoostAtDays : null,
      bonusXp: daily.bonusXp,
      bonusCoins: daily.bonusCoins,
    });
  }
  if (progress.challenges.enabled) {
    const challenges = progress.challenges;
    blocks.push({
      kind: 'challenges',
      count: challenges.count,
      target: challenges.minChallenges,
      claimedToday: null,
      dayRule: null,
      boostPercent: challenges.boostPercent,
      nextBoostAt: challenges.nextBoostAtCount > 0 ? challenges.nextBoostAtCount : null,
      bonusXp: challenges.bonusXp,
      bonusCoins: challenges.bonusCoins,
    });
  }
  return blocks;
}

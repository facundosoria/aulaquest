import {
  courseStreakBlocks,
  STREAK_FIELDS,
  STREAK_GROUPS,
  streakSettingsDraft,
  streakSettingsErrors,
  streakSettingsPayload,
} from './course-streaks.view';
import { streakProgressFixture, streakSettingsFixture } from './course-streaks.testing';

describe('streak settings mapper and validation', () => {
  it('round trips the complete contract including disabled groups and zero bonuses or boost percentages', () => {
    const settings = streakSettingsFixture();
    settings.dailyStreak.bonusXp = 0;
    settings.dailyStreak.boostStepPercent = 0;
    settings.challengeStreak.boostMaxPercent = 0;
    expect(streakSettingsPayload(streakSettingsDraft(settings))).toEqual(settings);
  });

  it('accepts the two day rules and rejects unknown rules', () => {
    const draft = streakSettingsDraft(streakSettingsFixture());
    for (const rule of ['ANY_PASSED', 'DAILY_GOAL'] as const) {
      draft.dayRule = rule;
      expect(streakSettingsPayload(draft)?.dailyStreak.dayRule).toBe(rule);
    }
    draft.dayRule = 'OTHER';
    expect(streakSettingsErrors(draft)['dailyStreak.dayRule']).toBeTruthy();
    expect(streakSettingsPayload(draft)).toBeNull();
  });

  it('always sends the zone of the platform, whatever zone the cohort had saved', () => {
    const saved = { ...streakSettingsFixture(), timezone: 'Europe/Madrid' };
    const draft = streakSettingsDraft(saved);
    expect(draft).toEqual(streakSettingsDraft(streakSettingsFixture()));
    expect(streakSettingsPayload(draft)?.timezone).toBe('America/Argentina/Buenos_Aires');
  });

  it('caps bonuses and boost percentages, also in a disabled group', () => {
    const draft = streakSettingsDraft(streakSettingsFixture());
    draft.groups.dailyGoal.values.bonusXp = '10000001';
    draft.groups.dailyStreak.values.bonusCoins = '99999999999999999999';
    draft.groups.dailyStreak.values.boostStepPercent = '1001';
    draft.groups.challengeStreak.values.boostMaxPercent = '99999999999999999999';
    expect(streakSettingsErrors(draft)).toEqual({
      'dailyGoal.bonusXp': 'courses.streaks.validation.maximumReward',
      'dailyStreak.bonusCoins': 'courses.streaks.validation.maximumReward',
      'dailyStreak.boostStepPercent': 'courses.streaks.validation.maximumPercent',
      'challengeStreak.boostMaxPercent': 'courses.streaks.validation.maximumPercent',
    });
    expect(streakSettingsPayload(draft)).toBeNull();

    draft.groups.dailyGoal.values.bonusXp = '10000000';
    draft.groups.dailyStreak.values.bonusCoins = '10000000';
    draft.groups.dailyStreak.values.boostStepPercent = '1000';
    draft.groups.challengeStreak.values.boostMaxPercent = '1000';
    expect(streakSettingsErrors(draft)).toEqual({});
    expect(streakSettingsPayload(draft)?.dailyGoal.bonusXp).toBe(10_000_000);
  });

  for (const group of STREAK_GROUPS) {
    for (const field of STREAK_FIELDS[group]) {
      it(`rejects blank, negative, fractional, non-decimal and nonnumeric ${group}.${field}`, () => {
        for (const value of ['', '-1', '1.5', '1e3', '0x10', 'NaN', 'Infinity']) {
          const draft = streakSettingsDraft(streakSettingsFixture());
          draft.groups[group].values[field] = value;
          expect(streakSettingsErrors(draft)[`${group}.${field}`]).toBeTruthy();
          expect(streakSettingsPayload(draft)).toBeNull();
        }
      });
    }
  }

  it('requires positive thresholds and boost intervals but accepts zero bonuses and boost percentages', () => {
    const draft = streakSettingsDraft(streakSettingsFixture());
    for (const group of STREAK_GROUPS)
      for (const field of STREAK_FIELDS[group]) draft.groups[group].values[field] = '0';
    expect(Object.keys(streakSettingsErrors(draft))).toEqual([
      'dailyGoal.targetChallenges',
      'dailyStreak.minDays',
      'dailyStreak.boostEveryDays',
      'challengeStreak.minChallenges',
      'challengeStreak.boostEveryChallenges',
    ]);
  });

  it('caps every positive streak count at the supported maximum', () => {
    const draft = streakSettingsDraft(streakSettingsFixture());
    for (const group of STREAK_GROUPS) draft.groups[group].enabled = true;
    draft.groups.dailyGoal.values.targetChallenges = '101';
    draft.groups.dailyStreak.values.minDays = '101';
    draft.groups.dailyStreak.values.boostEveryDays = '101';
    draft.groups.challengeStreak.values.minChallenges = '101';
    draft.groups.challengeStreak.values.boostEveryChallenges = '101';
    expect(Object.keys(streakSettingsErrors(draft))).toEqual([
      'dailyGoal.targetChallenges',
      'dailyStreak.minDays',
      'dailyStreak.boostEveryDays',
      'challengeStreak.minChallenges',
      'challengeStreak.boostEveryChallenges',
    ]);
    for (const group of STREAK_GROUPS)
      for (const field of STREAK_FIELDS[group]) {
        if (draft.groups[group].values[field] === '101') {
          draft.groups[group].values[field] = '100';
        }
      }
    expect(streakSettingsErrors(draft)).toEqual({});
  });

  it('does not apply the editable maximum to values in a disabled group', () => {
    const draft = streakSettingsDraft(streakSettingsFixture());
    draft.groups.dailyStreak.enabled = false;
    draft.groups.dailyStreak.values.minDays = '150';
    draft.groups.dailyStreak.values.boostEveryDays = '120';

    expect(streakSettingsErrors(draft)).toEqual({});
    const dailyStreak = streakSettingsPayload(draft)?.dailyStreak;
    expect(dailyStreak?.enabled).toBe(false);
    expect(dailyStreak?.minDays).toBe(150);
    expect(dailyStreak?.boostEveryDays).toBe(120);
  });
});

describe('courseStreakBlocks', () => {
  it('shows only enabled engine blocks', () => {
    const progress = streakProgressFixture();
    expect(courseStreakBlocks(progress).map(block => block.kind)).toEqual([
      'dailyGoal',
      'daily',
      'challenges',
    ]);
    progress.dailyGoal.enabled = false;
    expect(courseStreakBlocks(progress).map(block => block.kind)).toEqual(['daily', 'challenges']);
    progress.daily.enabled = false;
    progress.challenges.enabled = false;
    expect(courseStreakBlocks(progress)).toEqual([]);
    expect(courseStreakBlocks(undefined)).toEqual([]);
  });

  it('maps counts, rewards, paid status and boosts without clamping the real streak', () => {
    const progress = streakProgressFixture();
    progress.daily.claimedToday = true;
    progress.challenges.nextBoostAtCount = 0;
    const blocks = courseStreakBlocks(progress);
    expect(blocks[0]).toEqual({
      kind: 'dailyGoal',
      count: 2,
      target: 3,
      claimedToday: false,
      dayRule: null,
      boostPercent: null,
      nextBoostAt: null,
      bonusXp: 50,
      bonusCoins: 100,
    });
    expect(blocks[1]).toEqual({
      kind: 'daily',
      count: 4,
      target: 3,
      claimedToday: true,
      dayRule: 'DAILY_GOAL',
      boostPercent: 5,
      nextBoostAt: 10,
      bonusXp: 20,
      bonusCoins: 40,
    });
    expect(blocks[2]).toEqual({
      kind: 'challenges',
      count: 6,
      target: 3,
      claimedToday: null,
      dayRule: null,
      boostPercent: 1,
      nextBoostAt: null,
      bonusXp: 5,
      bonusCoins: 10,
    });
  });

  it('maps the engine zero sentinel to no upcoming boost', () => {
    const progress = streakProgressFixture();
    progress.daily.nextBoostAtDays = 0;
    progress.challenges.nextBoostAtCount = 0;

    expect(courseStreakBlocks(progress).map(block => block.nextBoostAt)).toEqual([
      null,
      null,
      null,
    ]);
  });

  it('keeps streak counts, targets and boost milestones above 100', () => {
    const progress = streakProgressFixture();
    progress.daily.days = 150;
    progress.daily.minDays = 120;
    progress.daily.nextBoostAtDays = 120;
    progress.challenges.count = 150;
    progress.challenges.minChallenges = 120;
    progress.challenges.nextBoostAtCount = 120;

    const blocks = courseStreakBlocks(progress);
    expect([blocks[1].count, blocks[1].target, blocks[1].nextBoostAt]).toEqual([150, 120, 120]);
    expect([blocks[2].count, blocks[2].target, blocks[2].nextBoostAt]).toEqual([150, 120, 120]);
  });
});

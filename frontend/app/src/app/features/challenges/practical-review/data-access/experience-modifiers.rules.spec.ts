import { ExperienceModifier } from './attempt-feedback.models';
import {
  adjustmentModifiersOf,
  streakBonusesOf,
  streakBoostsOf,
} from './experience-modifiers.rules';

describe('experience modifier rules', () => {
  it('orders positive streak boosts and ignores unknown modifiers', () => {
    const modifiers = [
      { type: 'CHALLENGE_STREAK_BOOST', bonusXp: 3, streakLength: 2, boostPercent: 5 },
      { type: 'DAILY_STREAK_BOOST', bonusXp: 4, streakLength: 3, boostPercent: 10 },
      { type: 'DAILY_STREAK_BOOST', bonusXp: 0, streakLength: 1, boostPercent: 0 },
      { type: 'DAILY_GOAL', bonusXp: 2, streakLength: 1, bonusCoins: 1 },
      { type: 'CAP', bonusXp: -1 },
      { type: 'UNKNOWN', bonusXp: 7 },
    ] as ExperienceModifier[];
    expect(streakBoostsOf(modifiers).map(item => item.type)).toEqual([
      'DAILY_STREAK_BOOST',
      'CHALLENGE_STREAK_BOOST',
    ]);
    expect(streakBonusesOf(modifiers).map(item => item.type)).toEqual(['DAILY_GOAL']);
    expect(adjustmentModifiersOf(modifiers).map(item => item.type)).toEqual(['CAP']);
  });
});

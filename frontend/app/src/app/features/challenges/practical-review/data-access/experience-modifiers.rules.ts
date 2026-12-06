import {
  ExperienceModifier,
  STREAK_BOOST_TYPES,
  isAdjustmentModifier,
  isStreakBonus,
  isStreakBoost,
} from './attempt-feedback.models';

export function streakBoostsOf(modifiers: readonly ExperienceModifier[]) {
  return modifiers
    .filter(isStreakBoost)
    .filter(item => item.bonusXp > 0)
    .sort((a, b) => STREAK_BOOST_TYPES.indexOf(a.type) - STREAK_BOOST_TYPES.indexOf(b.type));
}

export function streakBonusesOf(modifiers: readonly ExperienceModifier[]) {
  return modifiers.filter(isStreakBonus);
}

export function adjustmentModifiersOf(modifiers: readonly ExperienceModifier[]) {
  return modifiers.filter(isAdjustmentModifier);
}

import { I18nParams, I18nPort } from '../../../core/i18n';
import { RegionalFormatService } from '../../../core/format';
import {
  ExperienceModifier,
  MotorExperienceBreakdown,
} from '../practical-review/data-access/attempt-feedback.models';

const KEY = 'practicalReview.resultSummary';

/** What one line of the breakdown stands for. */
export type ExperienceLineKind =
  'base' | 'criterion' | 'item' | 'adjustment' | 'streak-boost' | 'streak-bonus';

/** One line of "where the XP comes from": its text, already translated, and its signed XP. */
export interface ExperienceLine {
  /** The row id (`base`, `criterion-…`) or the modifier type (`AI_ADJUSTMENT`, …) it comes from. */
  id: string;
  kind: ExperienceLineKind;
  label: string;
  /** XP the line adds (negative when it takes some away). */
  xp: number;
}

/** Order Motor applies the modifiers in, which is the order the lines are shown in. */
const MODIFIER_ORDER: readonly ExperienceModifier['type'][] = [
  'AI_ADJUSTMENT',
  'CAP',
  'ITEM_XP_BOOST',
  'ITEM_COINS_BOOST',
  'DAILY_STREAK_BOOST',
  'CHALLENGE_STREAK_BOOST',
  'DAILY_GOAL',
  'DAILY_STREAK',
  'CHALLENGE_STREAK',
];

/** What changes from one kind of challenge to the other when the lines are drawn. */
export interface ExperienceLinesOptions {
  /** Key of the sentence of the base row; the rubric one does not fit a challenge without a rubric. */
  baseLabelKey?: string;
  /**
   * Name of a rubric row (a criterion or a dimension). A practical challenge gives each criterion
   * its own row; without this the row id stands in for the name.
   */
  rowLabel?: (rowId: string) => string;
}

/**
 * Turns Motor's experience breakdown into the lines that tell where the XP comes from, the same
 * for a theoretical and a practical challenge: the base row, the rubric rows that earned XP (the
 * practical ones), then each modifier in Motor's order, the AI usage adjustment among them.
 * Modifiers that moved no XP are left out, except the streak bonuses, whose sentence also tells
 * the coins they gave.
 * @param breakdown   Motor's breakdown of the XP of the attempt
 * @param i18n        translates the sentences
 * @param regional    formats the numbers for the user's region
 * @param options     the base sentence and the names of the rubric rows
 * @returns the lines, empty when Motor sent no breakdown
 */
export function experienceBreakdownLines(
  breakdown: MotorExperienceBreakdown | null | undefined,
  i18n: I18nPort,
  regional: RegionalFormatService,
  options: ExperienceLinesOptions = {},
): ExperienceLine[] {
  const { baseLabelKey = `${KEY}.baseExperience`, rowLabel } = options;
  if (!breakdown) return [];
  const t = (key: string, params?: I18nParams): string => i18n.t(`${KEY}.${key}`, params);
  const count = (value: number): string => regional.number(value, '1.0-0');
  const signed = (value: number): string => {
    const formatted = regional.number(value, '1.0-0');
    return value > 0 ? `+${formatted}` : formatted;
  };
  const lines: ExperienceLine[] = [];

  const base = breakdown.rows.find(row => row.rowId === 'base');
  if (base) {
    lines.push({
      id: 'base',
      kind: 'base',
      label: i18n.t(baseLabelKey, { value: count(base.xpAwarded) }),
      xp: base.xpAwarded,
    });
  }

  for (const row of breakdown.rows) {
    if (row.rowId === 'base' || !Number.isFinite(row.xpAwarded) || row.xpAwarded <= 0) continue;
    lines.push({
      id: row.rowId,
      kind: 'criterion',
      label: rowLabel?.(row.rowId) ?? row.rowId,
      xp: row.xpAwarded,
    });
  }

  const ordered = [...breakdown.modifiers].sort(
    (a, b) => MODIFIER_ORDER.indexOf(a.type) - MODIFIER_ORDER.indexOf(b.type),
  );
  for (const modifier of ordered) {
    const delta = signed(modifier.bonusXp);
    switch (modifier.type) {
      case 'ITEM_COINS_BOOST':
        break;
      case 'AI_ADJUSTMENT':
        if (modifier.bonusXp === 0) break;
        lines.push({
          id: modifier.type,
          kind: 'adjustment',
          label: t('aiAdjustment', { score: count(modifier.aiUsageScore), delta }),
          xp: modifier.bonusXp,
        });
        break;
      case 'CAP':
        if (modifier.bonusXp === 0) break;
        lines.push({
          id: modifier.type,
          kind: 'adjustment',
          label: t('capAdjustment', { delta }),
          xp: modifier.bonusXp,
        });
        break;
      case 'ITEM_XP_BOOST':
        if (modifier.bonusXp === 0) break;
        lines.push({
          id: modifier.type,
          kind: 'item',
          label: t('xpBoostItem', {
            multiplier: regional.number(modifier.multiplier, '1.0-2'),
            delta,
          }),
          xp: modifier.bonusXp,
        });
        break;
      case 'DAILY_STREAK_BOOST':
      case 'CHALLENGE_STREAK_BOOST': {
        if (modifier.bonusXp === 0) break;
        const daily = modifier.type === 'DAILY_STREAK_BOOST';
        const unit = daily
          ? modifier.streakLength === 1
            ? 'streakDayOne'
            : 'streakDayOther'
          : modifier.streakLength === 1
            ? 'streakChallengeOne'
            : 'streakChallengeOther';
        lines.push({
          id: modifier.type,
          kind: 'streak-boost',
          label: t(daily ? 'streakDailyBoost' : 'streakChallengeBoost', {
            count: count(modifier.streakLength),
            percent: regional.number(modifier.boostPercent, '1.0-2'),
            unit: t(unit),
          }),
          xp: modifier.bonusXp,
        });
        break;
      }
      case 'DAILY_GOAL':
      case 'DAILY_STREAK':
      case 'CHALLENGE_STREAK': {
        const key =
          modifier.type === 'DAILY_GOAL'
            ? 'dailyGoalBonus'
            : modifier.type === 'DAILY_STREAK'
              ? 'dailyStreakBonus'
              : 'challengeStreakBonus';
        lines.push({
          id: modifier.type,
          kind: 'streak-bonus',
          label: t(key, {
            count: count(modifier.streakLength),
            delta,
            coins: count(modifier.bonusCoins),
          }),
          xp: modifier.bonusXp,
        });
        break;
      }
    }
  }
  return lines;
}

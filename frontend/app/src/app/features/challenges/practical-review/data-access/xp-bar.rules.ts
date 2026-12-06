import { RegionalFormatService } from '../../../../core/format';
import { I18nParams, I18nPort } from '../../../../core/i18n';

import { breakdownColor } from '../ui/result-breakdown/breakdown-colors';
import { XpBarGroup, XpBarPenalty, XpBarSegment } from '../ui/xp-bar/xp-bar.component';
import {
  ExperienceModifier,
  MotorExperienceBreakdown,
  isStreakBonus,
  isStreakBoost,
} from './attempt-feedback.models';
import { BreakdownRow, ResultBreakdown } from './attempt-feedback.rules';
import { breakdownRowName, rowNamers } from './breakdown-row-name';
import { streakBonusesOf, streakBoostsOf } from './experience-modifiers.rules';

const KEY = 'practicalReview.outcome';

/** One boost of the attempt, with what it added and how it is explained. */
export interface OutcomeBoostView {
  readonly id: string;
  readonly kind: 'item' | 'streak';
  readonly icon: 'xp-boost' | 'coins-boost' | 'fire';
  readonly tier: number;
  readonly name: string;
  readonly detail: string;
  readonly xp: number;
  readonly xpText: string;
  readonly coins: number;
  readonly coinsText: string | null;
}

/** Computed XP bar model shared by the Summary and Review tabs. */
export interface OutcomeXpBarModel {
  readonly criteriaXp: number | null;
  readonly boosts: readonly OutcomeBoostView[];
  readonly otherModifiers: readonly ExperienceModifier[];
  readonly exactBarMatch: boolean;
  readonly segments: readonly XpBarSegment[];
  readonly groups: readonly XpBarGroup[];
  readonly fillPercent: number | null;
  /** The negative adjustments, drawn as a last segment that takes XP back from the end. */
  readonly penalty: XpBarPenalty | null;
  readonly ariaLabel: string;
  readonly discrepancy: string | null;
}

export function formatOutcomeXp(regional: RegionalFormatService, value: number): string {
  return regional.number(value, '1.0-2');
}

export function formatSignedOutcomeXp(regional: RegionalFormatService, value: number): string {
  const formatted = formatOutcomeXp(regional, Math.abs(value));
  if (value > 0) return `+${formatted}`;
  if (value < 0) return `−${formatted}`;
  return formatted;
}

function t(i18n: I18nPort, tail: string, params?: I18nParams): string {
  return i18n.t(`${KEY}.${tail}`, params);
}

/** Returns the backend XP awarded for a breakdown row, or null when missing. */
export function experienceForRow(
  experienceBreakdown: MotorExperienceBreakdown | null,
  row: BreakdownRow,
): number | null {
  const rows = experienceBreakdown?.rows;
  if (!rows) return null;
  const prefixed = row.dimension === null ? `criterion-${row.id}` : `dimension-${row.dimension}`;
  const entry = rows.find(item => item.rowId === prefixed || item.rowId === row.id);
  return entry ? entry.xpAwarded : null;
}

/** Builds the boost views from backend modifiers; zero-XP item boosts are shown only when passed. */
export function buildOutcomeBoosts(
  experienceBreakdown: MotorExperienceBreakdown | null,
  i18n: I18nPort,
  regional: RegionalFormatService,
  passed = false,
): readonly OutcomeBoostView[] {
  const modifiers = experienceBreakdown?.modifiers ?? [];
  const views: OutcomeBoostView[] = [];
  // A zero-XP boost on a passed attempt means the cap absorbed it, which `itemDetailCapped` explains.
  // On a failed attempt there was no XP to multiply, so a boost row would read as a lost bonus; the
  // consumed item still shows in the "items used" chips of the summary.
  const itemBoosts = modifiers.filter(
    (modifier): modifier is Extract<ExperienceModifier, { type: 'ITEM_XP_BOOST' }> =>
      modifier.type === 'ITEM_XP_BOOST' &&
      (modifier.bonusXp > 0 || (passed && modifier.bonusXp === 0)),
  );
  itemBoosts.forEach((item, index) => {
    views.push({
      id: index === 0 ? 'item-xp-boost' : `item-xp-boost-${index}`,
      kind: 'item',
      icon: 'xp-boost',
      tier: Math.max(1, Math.min(3, Math.round(item.multiplier))),
      name: t(i18n, 'boosts.itemName'),
      detail: t(i18n, item.bonusXp > 0 ? 'boosts.itemDetail' : 'boosts.itemDetailCapped', {
        multiplier: regional.number(item.multiplier, '1.0-2'),
      }),
      xp: item.bonusXp,
      xpText: formatOutcomeXp(regional, item.bonusXp),
      coins: 0,
      coinsText: null,
    });
  });
  const coinBoosts = modifiers.filter(
    (modifier): modifier is Extract<ExperienceModifier, { type: 'ITEM_COINS_BOOST' }> =>
      modifier.type === 'ITEM_COINS_BOOST' && (modifier.bonusXp > 0 || modifier.bonusCoins > 0),
  );
  coinBoosts.forEach((item, index) => {
    views.push({
      id: index === 0 ? 'item-coins-boost' : `item-coins-boost-${index}`,
      kind: 'item',
      icon: 'coins-boost',
      tier: Math.max(1, Math.min(3, Math.round(item.multiplier))),
      name: t(i18n, 'boosts.coinItemName'),
      detail: t(i18n, 'boosts.coinItemDetail', {
        multiplier: regional.number(item.multiplier, '1.0-2'),
      }),
      xp: item.bonusXp,
      xpText: formatOutcomeXp(regional, item.bonusXp),
      coins: item.bonusCoins,
      coinsText: item.bonusCoins > 0 ? regional.number(item.bonusCoins, '1.0-0') : null,
    });
  });
  for (const streak of streakBoostsOf(modifiers)) {
    const daily = streak.type === 'DAILY_STREAK_BOOST';
    views.push({
      id: daily ? 'daily-streak' : 'challenge-streak',
      kind: 'streak',
      icon: 'fire',
      tier: 1,
      name: t(i18n, daily ? 'boosts.dailyName' : 'boosts.challengeName'),
      detail: t(i18n, daily ? 'boosts.dailyDetail' : 'boosts.challengeDetail', {
        count: regional.number(streak.streakLength, '1.0-0'),
        unit: t(
          i18n,
          daily
            ? streak.streakLength === 1
              ? 'streakDayOne'
              : 'streakDayOther'
            : streak.streakLength === 1
              ? 'streakChallengeOne'
              : 'streakChallengeOther',
        ),
        percent: regional.number(streak.boostPercent, '1.0-2'),
      }),
      xp: streak.bonusXp,
      xpText: formatOutcomeXp(regional, streak.bonusXp),
      coins: 0,
      coinsText: null,
    });
  }
  for (const bonus of streakBonusesOf(modifiers)) {
    if (bonus.bonusXp <= 0 && bonus.bonusCoins <= 0) continue;
    const isDaily = bonus.type === 'DAILY_GOAL' || bonus.type === 'DAILY_STREAK';
    const nameKey =
      bonus.type === 'DAILY_GOAL'
        ? 'boosts.dailyGoalName'
        : bonus.type === 'DAILY_STREAK'
          ? 'boosts.dailyName'
          : 'boosts.challengeName';
    views.push({
      id: `bonus-${bonus.type.toLowerCase()}`,
      kind: 'streak',
      icon: 'fire',
      tier: 1,
      name: t(i18n, nameKey),
      detail: t(i18n, 'boosts.bonusDetail', {
        count: regional.number(bonus.streakLength, '1.0-0'),
        unit: t(
          i18n,
          isDaily
            ? bonus.streakLength === 1
              ? 'streakDayOne'
              : 'streakDayOther'
            : bonus.streakLength === 1
              ? 'streakChallengeOne'
              : 'streakChallengeOther',
        ),
        coins: regional.number(bonus.bonusCoins, '1.0-0'),
      }),
      xp: bonus.bonusXp,
      xpText: formatOutcomeXp(regional, bonus.bonusXp),
      coins: bonus.bonusCoins,
      coinsText: bonus.bonusCoins > 0 ? regional.number(bonus.bonusCoins, '1.0-0') : null,
    });
  }
  return views;
}

/**
 * Computes the stacked XP bar segments, group labels, exact match flag, and discrepancy notice
 * directly from backend breakdown and experience data.
 */
export function buildOutcomeXpBar(params: {
  breakdown: ResultBreakdown | null;
  verdict: string | null;
  experience: number | null;
  experienceBreakdown: MotorExperienceBreakdown | null;
  maxExperience?: number | null;
  i18n: I18nPort;
  regional: RegionalFormatService;
}): OutcomeXpBarModel {
  const { breakdown, verdict, experience, experienceBreakdown, maxExperience, i18n, regional } =
    params;
  const passed = verdict === 'PASSED';
  const visibleRows = (breakdown?.rows ?? []).filter(
    row => row.state !== 'notApplicable' && row.weight !== 0,
  );
  const boosts = buildOutcomeBoosts(experienceBreakdown, i18n, regional, passed);
  const modifiers = experienceBreakdown?.modifiers ?? [];
  const otherModifiers = modifiers.filter(modifier => {
    if (modifier.type === 'ITEM_XP_BOOST' && modifier.bonusXp > 0) return false;
    if (modifier.type === 'ITEM_COINS_BOOST' && (modifier.bonusXp > 0 || modifier.bonusCoins > 0)) {
      return false;
    }
    if (isStreakBoost(modifier) && modifier.bonusXp > 0) return false;
    if (isStreakBonus(modifier) && (modifier.bonusXp > 0 || modifier.bonusCoins > 0)) return false;
    return modifier.bonusXp !== 0;
  });

  const rows = experienceBreakdown?.rows;
  let criteriaXp: number | null = null;
  if (rows && rows.length > 0 && visibleRows.length > 0) {
    let total = 0;
    let complete = true;
    for (const row of visibleRows) {
      const xp = experienceForRow(experienceBreakdown, row);
      if (xp === null) {
        complete = false;
        break;
      }
      total += xp;
    }
    if (complete) criteriaXp = total;
  }

  const awardedExperience = experience ?? experienceBreakdown?.totalAwarded ?? null;

  const matchedIds = new Set(
    visibleRows.flatMap(row => {
      const prefixed =
        row.dimension === null ? `criterion-${row.id}` : `dimension-${row.dimension}`;
      return [prefixed, row.id];
    }),
  );
  const unmatchedRows = (rows ?? []).filter(
    item => item.xpAwarded !== 0 && !matchedIds.has(item.rowId),
  );
  const hasNegativeRow = (rows ?? []).some(item => item.xpAwarded < 0);

  const boostsSum = boosts.reduce((sum, boost) => sum + boost.xp, 0);
  const adjustmentsSum = otherModifiers.reduce((sum, modifier) => sum + modifier.bonusXp, 0);
  const exactBarMatch =
    criteriaXp !== null &&
    awardedExperience !== null &&
    unmatchedRows.length === 0 &&
    !hasNegativeRow &&
    Math.abs(criteriaXp + boostsSum + adjustmentsSum - awardedExperience) <= 0.015;

  // Negative adjustments are penalties; a positive adjustment keeps the neutral name.
  const adjustmentsName = t(i18n, adjustmentsSum < 0 ? 'bar.penalties' : 'bar.adjustments');
  const namers = rowNamers(i18n);
  const segments: XpBarSegment[] = [];
  if (passed && exactBarMatch) {
    visibleRows.forEach((row, index) => {
      const xp = experienceForRow(experienceBreakdown, row);
      if (xp === null || xp < 0) return;
      segments.push({
        id: row.id,
        name: breakdownRowName(row, namers),
        xp,
        xpText: formatOutcomeXp(regional, xp),
        color: breakdownColor(index),
        striped: false,
      });
    });
    for (const boost of boosts) {
      if (boost.xp <= 0) continue;
      segments.push({
        id: boost.id,
        name: boost.name,
        xp: boost.xp,
        xpText: boost.xpText,
        color: 'var(--accent-gold)',
        striped: true,
      });
    }
  }

  const groups: XpBarGroup[] = [];
  if (segments.length > 0) {
    const criteriaSegments = segments.filter(segment => !segment.striped);
    const boostSegments = segments.filter(segment => segment.striped);
    if (criteriaSegments.length > 0) {
      const sum = criteriaSegments.reduce((acc, segment) => acc + segment.xp, 0);
      groups.push({
        key: 'criteria',
        label: t(i18n, 'bar.criteria'),
        xp: sum,
        xpText: formatOutcomeXp(regional, sum),
      });
    }
    if (boostSegments.length > 0) {
      const sum = boostSegments.reduce((acc, segment) => acc + segment.xp, 0);
      groups.push({
        key: 'boosts',
        label: t(i18n, 'bar.boosts'),
        xp: sum,
        xpText: `+${formatOutcomeXp(regional, sum)}`,
      });
    }
    if (adjustmentsSum !== 0) {
      groups.push({
        key: 'adjustments',
        label: adjustmentsName,
        xp: adjustmentsSum,
        xpText: formatSignedOutcomeXp(regional, adjustmentsSum),
      });
    }
  }

  const hasValidMax =
    typeof maxExperience === 'number' && Number.isFinite(maxExperience) && maxExperience > 0;
  // Penalties are drawn on top of everything earned: the bar first grows to the gross XP and the
  // penalty then takes its share back from the end.
  const penalty: XpBarPenalty | null =
    segments.length > 0 && adjustmentsSum < 0
      ? {
          xp: Math.abs(adjustmentsSum),
          name: adjustmentsName,
          xpText: formatSignedOutcomeXp(regional, adjustmentsSum),
        }
      : null;
  const filledXp = penalty
    ? segments.reduce((sum, segment) => sum + segment.xp, 0)
    : awardedExperience;
  // Honest fallback: when maxExperience is absent or non-positive, leave fillPercent null (100%
  // track) instead of inventing a denominator.
  const fillPercent =
    hasValidMax && filledXp !== null && Number.isFinite(filledXp)
      ? filledXp <= 0
        ? 0
        : Math.min(100, (filledXp / maxExperience) * 100)
      : null;

  const parts = segments.map(
    segment => `${segment.name}: ${segment.striped ? '+' : ''}${segment.xpText} XP`,
  );
  if (segments.length > 0 && adjustmentsSum !== 0) {
    parts.push(`${adjustmentsName}: ${formatSignedOutcomeXp(regional, adjustmentsSum)} XP`);
  }
  if (awardedExperience !== null) {
    parts.push(
      hasValidMax
        ? t(i18n, 'bar.totalOfMax', {
            value: formatOutcomeXp(regional, awardedExperience),
            max: formatOutcomeXp(regional, maxExperience),
          })
        : t(i18n, 'bar.total', { value: formatOutcomeXp(regional, awardedExperience) }),
    );
  }
  const ariaLabel = t(i18n, 'bar.aria', { parts: parts.join('. ') });

  const hasPartial =
    criteriaXp !== null ||
    (rows?.length ?? 0) > 0 ||
    boosts.length > 0 ||
    otherModifiers.length > 0;
  const discrepancy =
    passed && !exactBarMatch && awardedExperience !== null && hasPartial
      ? t(i18n, 'boosts.discrepancy', {
          total: formatOutcomeXp(regional, awardedExperience),
        })
      : null;

  return {
    criteriaXp,
    boosts,
    otherModifiers,
    exactBarMatch,
    segments,
    groups,
    fillPercent,
    penalty,
    ariaLabel,
    discrepancy,
  };
}

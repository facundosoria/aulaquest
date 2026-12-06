// Business rules of the ranking (02-modelo-de-datos.md §7 "Reglas del ranking").
// Pure functions, without Angular or rxjs: tested directly with Vitest. The backend sorts the
// cohort and assigns positions and zones; the page only reads them with these rules.

import {
  RankingAnonRow,
  RankingGroupMembers,
  RankingOrder,
  RankingRow,
  RankingRules,
  TiebreakCriterion,
  Zone,
} from '../data-access/ranking.models';
import { defaultRules } from '../data-access/ranking-settings.transport';
import { compareText } from '../../../core/format';

/**
 * Row of somebody else as the student view shows it (RF-RNK-03): the stats under the given
 * pseudonym, with no id, name, file number or photo, even if the row came identified.
 */
export function censorRow(row: RankingRow | RankingAnonRow, pseudonym: string): RankingAnonRow {
  const { studentId, name, lastName, fileNumber, photoUrl, ...stats } = row as Partial<RankingRow> &
    RankingAnonRow;
  void [studentId, name, lastName, fileNumber, photoUrl];
  return { ...stats, pseudonym };
}

/** RF-RNK-09: the P90/P10 percentiles are only activated with 10 or more enrolled. */
const MIN_ENROLLED_PERCENTILES = 10;

export function activeCutoffs(totalEnrolled: number): boolean {
  return totalEnrolled >= MIN_ENROLLED_PERCENTILES;
}

// Both rules are also evaluated over the student's ANONYMOUS rows (`RankingAnonRow`),
// which keep `zone`, `lostLives` and `mandatoryPassedPct`. That is why the
// parameter is the subset of fields the rule needs, not the whole `RankingRow`.
type PromotionData = Pick<
  RankingRow,
  'rankingState' | 'zone' | 'lostLives' | 'mandatoryPassedPct'
> &
  Partial<Pick<RankingRow, 'mandatoryTotal'>>;
type RiskData = Pick<RankingRow, 'rankingState' | 'zone' | 'mandatoryPassedPct' | 'mandatoryTotal'>;

/** Conditions that must be met before a student can occupy a P90 place. */
export function meetsPromotionRequirements(
  row: Pick<PromotionData, 'lostLives' | 'mandatoryPassedPct' | 'mandatoryTotal'>,
  rules: RankingRules = defaultRules,
): boolean {
  return (
    row.lostLives !== null &&
    row.lostLives <= rules.maxLostLives &&
    row.mandatoryPassedPct >= rules.promotionPct &&
    row.mandatoryTotal !== 0
  );
}

/**
 * Promotion candidate (RF-RNK-05): P90 **and** never lost a life **and** 100 % of
 * mandatory items passed.
 * An unavailable historical count does not prove that no life was lost.
 */
export function isCandidatePromotion(
  row: PromotionData,
  rules: RankingRules = defaultRules,
): boolean {
  if (row.rankingState) return row.rankingState === 'candidate';
  return row.zone === 'p90' && meetsPromotionRequirements(row, rules);
}

/**
 * A positive threshold keeps P10 by place when there are no mandatory challenges.
 * Otherwise the percentage must be strictly below the configured threshold.
 */
export function inRiskRegularity(row: RiskData, rules: RankingRules = defaultRules): boolean {
  if (row.rankingState) return row.rankingState === 'risk';
  return (
    row.zone === 'p10' &&
    rules.riskPct > 0 &&
    (row.mandatoryTotal === 0 || row.mandatoryPassedPct < rules.riskPct)
  );
}

/** XP or Score between a row and the position right above it (the next one to reach). */
export type PositionGap =
  | { kind: 'top' }
  | { kind: 'tied'; position: number }
  | { kind: 'behind'; position: number; xp?: number; score?: number };

/**
 * How far a row is from the closest position above it in the same list the ranking shows. A
 * student's list is trimmed (1, 2, 3 … 10 … 41), so that may be several places up: the gap names
 * the place it measures against. `top` for the first place; `tied` when that row has the same
 * primary metric (the tiebreak decides). Null when no row above is in the list.
 */
export function positionGap(
  row: Pick<RankingRow, 'position' | 'xpTotal'> & Partial<Pick<RankingRow, 'avgScore'>>,
  rows: readonly (Pick<RankingRow, 'position' | 'xpTotal'> &
    Partial<Pick<RankingRow, 'avgScore'>>)[],
  order: RankingOrder = 'XP',
): PositionGap | null {
  if (row.position <= 1) return { kind: 'top' };
  const above = rows.reduce<(typeof rows)[number] | null>(
    (best, r) => (r.position < row.position && (!best || r.position > best.position) ? r : best),
    null,
  );
  if (!above) return null;

  if (order === 'SCORE') {
    if (above.avgScore == null && row.avgScore == null) {
      return { kind: 'tied', position: above.position };
    }
    if (above.avgScore != null && row.avgScore != null) {
      const diff = Math.round((above.avgScore - row.avgScore) * 10) / 10;
      if (diff <= 0) {
        return { kind: 'tied', position: above.position };
      }
      return { kind: 'behind', position: above.position, score: diff };
    }
    if (above.avgScore != null && row.avgScore == null) {
      return { kind: 'behind', position: above.position, score: above.avgScore };
    }
    return { kind: 'tied', position: above.position };
  }

  const xp = above.xpTotal - row.xpTotal;
  if (xp < 0) return null; // The row above leads on requirements, not XP.
  return xp === 0
    ? { kind: 'tied', position: above.position }
    : { kind: 'behind', position: above.position, xp };
}

/**
 * One condition of the promotion (RF-RNK-05): met, still reachable (`pending`), lost for good
 * (`failed`) or unknown (no data).
 */
export type CheckState = 'ok' | 'pending' | 'failed' | 'unknown';

export interface PromotionChecklist {
  /** In the P90 zone; `unknown` while the zones are off (fewer than 10 enrolled, RF-RNK-09). */
  zone: CheckState;
  /**
   * Never lost a life. A lost life stays lost (the lives keep their history), so it is `failed`,
   * never `pending`; `unknown` when the source did not bring lost lives.
   */
  lostLives: CheckState;
  /** 100 % of the mandatory items passed. */
  mandatory: CheckState;
}

/**
 * The three conditions of {@link isCandidatePromotion}, one by one, so the student sees which
 * ones they already meet and which are missing instead of a bare percentile.
 */
export function promotionChecklist(
  row: PromotionData,
  totalEnrolled: number,
  rules: RankingRules = defaultRules,
): PromotionChecklist {
  return {
    zone: !activeCutoffs(totalEnrolled) ? 'unknown' : row.zone === 'p90' ? 'ok' : 'pending',
    lostLives:
      row.lostLives === null ? 'unknown' : row.lostLives <= rules.maxLostLives ? 'ok' : 'failed',
    mandatory:
      row.mandatoryTotal === 0
        ? 'unknown'
        : row.mandatoryPassedPct >= rules.promotionPct
          ? 'ok'
          : 'pending',
  };
}

/** Fields the RF-RNK-11 cascade reads; an anonymous row keeps all of them. */
export type RankData = Pick<RankingRow, 'xpTotal' | 'badges' | 'lostLives' | 'completedExercises'> &
  Partial<Pick<RankingRow, 'avgScore' | 'xpReachedAt'>>;

/** Where a row lands: its index in the input, its place and what settled a tie on the metric. */
export interface RankedPlace {
  index: number;
  position: number;
  /** Criterion that told it apart from a row with the same metric; null when none was needed. */
  tiebreak: TiebreakCriterion | null;
}

/** Second of the last XP movement; a row that never earned XP goes after everyone. */
function reachedAt(row: RankData): number {
  const time = row.xpReachedAt ? Date.parse(row.xpReachedAt) : NaN;
  return isNaN(time) ? Number.MAX_SAFE_INTEGER : Math.floor(time / 1000);
}

type Compare = (a: RankData, b: RankData) => number;

/**
 * The RF-RNK-11 cascade, in order: each one compares two rows and puts the better one first.
 * Lost lives only compare rows that both have them: `rankBy` makes the criterion neutral for a
 * tie where any row lacks the value.
 */
const CASCADE: readonly [TiebreakCriterion, Compare][] = [
  ['badges', (a, b): number => b.badges - a.badges],
  ['lostLives', (a, b): number => (a.lostLives ?? 0) - (b.lostLives ?? 0)],
  ['completedExercises', (a, b): number => b.completedExercises - a.completedExercises],
  ['reachedFirst', (a, b): number => reachedAt(a) - reachedAt(b)],
];

/**
 * Places a cohort by XP or by grade (rows without a grade after the rest), and breaks a tie on
 * that metric with the RF-RNK-11 cascade: more badges, fewer lost lives, more completed
 * exercises, first to reach that XP. Every row gets its own place (1, 2, 3, 4...): rows equal on
 * all of it keep the order they came in, and their note says nothing (no criterion told them
 * apart). `tiebreak` is the criterion that put a row behind the one above with its same metric.
 *
 * A row without lost lives (Accounting did not answer) is neither a clean record nor a worse one:
 * like the backend (T-25.2), the criterion is neutral for its whole tie, which the next one
 * settles. Counting it as 0 would put it ahead of a row that lost a life.
 */
export function rankBy(rows: readonly RankData[], order: RankingOrder): RankedPlace[] {
  const metric = (r: RankData): number =>
    order === 'SCORE' ? (r.avgScore ?? Number.NEGATIVE_INFINITY) : r.xpTotal;
  // Lost lives are only reached by rows equal on the metric and the badges: that is their tie.
  const tieOf = (r: RankData): string => `${metric(r)}|${r.badges}`;
  const livesUnknown = new Set(
    rows.filter(r => r.lostLives === null || r.lostLives === undefined).map(tieOf),
  );
  const cascade = CASCADE.map(([criterion, compare]): [TiebreakCriterion, Compare] =>
    criterion === 'lostLives'
      ? [criterion, (a, b): number => (livesUnknown.has(tieOf(a)) ? 0 : compare(a, b))]
      : [criterion, compare],
  );
  const settledBy = (a: RankData, b: RankData): TiebreakCriterion | null => {
    for (const [criterion, compare] of cascade) if (compare(a, b) !== 0) return criterion;
    return null;
  };
  const indexes = rows.map((_, i) => i);
  indexes.sort((i, j) => {
    const a = rows[i];
    const b = rows[j];
    if (metric(a) !== metric(b)) return metric(b) - metric(a);
    for (const [, compare] of cascade) {
      const cmp = compare(a, b);
      if (cmp !== 0) return cmp;
    }
    return i - j;
  });
  return indexes.map((index, at) => {
    const row = rows[index];
    const previous = at > 0 ? rows[indexes[at - 1]] : null;
    const next = at + 1 < indexes.length ? rows[indexes[at + 1]] : null;
    let tiebreak: TiebreakCriterion | null = null;
    if (previous && metric(previous) === metric(row)) tiebreak = settledBy(previous, row);
    else if (next && metric(next) === metric(row)) tiebreak = settledBy(row, next);
    return { index, position: at + 1, tiebreak };
  });
}

/** A group in the ranking of groups: its place, its averages and its members by course place. */
export interface RankedGroup {
  id: string;
  name: string;
  position: number;
  /** Members found in the ranking (a member that is not enrolled any more does not count). */
  size: number;
  /** XP of every member over their number: one who has not started lowers it. */
  avgXp: number;
  /** Grade of the members that have one; null when none has a grade yet (no grade is not a 0). */
  avgScore: number | null;
  members: RankingRow[];
}

/** One decimal, as the ranking shows its grades. */
function oneDecimal(value: number): number {
  return Math.round(value * 10) / 10;
}

/**
 * Ranking of the groups of a course: each group with the average XP of all its members and the
 * average grade of those that have one, by XP or by grade (then by the other metric, then by name),
 * each group with a place of its own. `locale` orders the names; the default language when omitted. A group with no member in the ranking is left out.
 */
export function rankGroups(
  rows: readonly RankingRow[],
  groups: readonly RankingGroupMembers[],
  order: RankingOrder,
  locale?: string,
): RankedGroup[] {
  const byId = new Map(rows.map(row => [row.studentId, row]));
  const built = groups.flatMap(group => {
    const members = group.memberIds
      .map(id => byId.get(id))
      .filter((row): row is RankingRow => row !== undefined)
      .sort((a, b) => a.position - b.position);
    if (members.length === 0) return [];
    const graded = members.filter(m => m.avgScore !== null && m.avgScore !== undefined);
    const avgXp = oneDecimal(members.reduce((sum, m) => sum + m.xpTotal, 0) / members.length);
    const avgScore = graded.length
      ? oneDecimal(graded.reduce((sum, m) => sum + (m.avgScore ?? 0), 0) / graded.length)
      : null;
    return [{ id: group.id, name: group.name, size: members.length, avgXp, avgScore, members }];
  });
  // A group with a grade goes before one without; two without a grade are level on it (their
  // difference would be NaN, which the sort reads as level but would skip the next criteria).
  const byScore = (a: { avgScore: number | null }, b: { avgScore: number | null }): number => {
    if (a.avgScore === null && b.avgScore === null) return 0;
    if (a.avgScore === null) return 1;
    if (b.avgScore === null) return -1;
    return b.avgScore - a.avgScore;
  };
  built.sort((a, b) => {
    const first = order === 'SCORE' ? byScore(a, b) : b.avgXp - a.avgXp;
    if (first !== 0) return first;
    const second = order === 'SCORE' ? b.avgXp - a.avgXp : byScore(a, b);
    return second || compareText(a.name, b.name, locale, { sensitivity: 'base' });
  });
  return built.map((group, i) => ({ ...group, position: i + 1 }));
}

/** Consecutive course places define the same zones in full and compact rankings. */
export function coursePlacement(place: number, total: number): { zone: Zone; percentile: number } {
  const decile = Math.max(1, Math.floor(total / 10));
  const zone: Zone = !activeCutoffs(total)
    ? 'none'
    : place <= decile
      ? 'p90'
      : place >= total - decile + 1
        ? 'p10'
        : 'none';
  return { zone, percentile: total > 0 ? Math.round(((total - place + 1) * 100) / total) : 0 };
}

/** Shared state classification after course zones have been resolved. */
export function standingOf(row: PromotionData): 'promo' | 'risk' | 'regular' {
  return isCandidatePromotion(row) ? 'promo' : inRiskRegularity(row) ? 'risk' : 'regular';
}

/** Stable source order breaks identical backend positions without losing the row identity. */
export function consecutiveCourseRows<T extends { position: number }>(
  rows: readonly T[],
  total: number,
): { row: T; sourceIndex: number; place: number; zone: Zone; percentile: number }[] {
  return rows
    .map((row, sourceIndex) => ({ row, sourceIndex }))
    .sort((a, b) => a.row.position - b.row.position)
    .map((entry, index) => {
      // A partial list (the student's) skips places: the bottom rows keep theirs.
      const place = rows.length < total ? Math.max(index + 1, entry.row.position) : index + 1;
      return { ...entry, place, ...coursePlacement(place, total) };
    });
}

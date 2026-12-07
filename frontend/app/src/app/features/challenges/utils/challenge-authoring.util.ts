import { RegionalFormatService } from '../../../core/format';

import {
  MAX_XP_FOR_HARDEST_DIFFICULTY,
  SettingsContext,
  XpRange,
} from '../types/challenge-settings';
import { Challenge, ChallengeDifficulty } from '../types/challenge-response';

/**
 * Determines whether the user can manage (edit, publish, content, remove) a challenge.
 * An administrator can manage all challenges; authors can manage their own challenges.
 */
export function canManageChallenge(
  item: Challenge,
  currentUserId: string | null,
  isAdmin: boolean,
): boolean {
  return isAdmin || (!!currentUserId && item.authorId === currentUserId);
}

/**
 * Formats an ISO date string with the active system date-time settings.
 * Returns the provided fallback when value is empty or invalid.
 */
export function formatChallengeDate(
  value: string | null | undefined,
  emptyFallback: string,
  unavailableFallback: string,
  formatter: Pick<RegionalFormatService, 'dateTime'>,
): string {
  if (!value) return emptyFallback;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return unavailableFallback;
  return formatter.dateTime(value);
}

/** Badge tone for a challenge status, shared by the catalog table and side panel. */
export function challengeStatusTone(status: Challenge['status']): 'success' | 'neutral' {
  return status === 'PUBLISHED' ? 'success' : 'neutral';
}

/**
 * Cuts an ISO date down to the `YYYY-MM-DDTHH:mm` a `datetime-local` input expects.
 * Any zone suffix or seconds are dropped as-is, so a `Z`/offset value shows that zone's time;
 * convert to local once the backend contract fixes whether due dates carry a zone.
 */
export function toDateTimeLocal(value: string | null | undefined): string {
  return (value ?? '').slice(0, 16);
}

/** Local `YYYY-MM-DD` of the given moment, the value and `min` a `date` input expect. */
export function localDateOf(moment: Date = new Date()): string {
  const month = String(moment.getMonth() + 1).padStart(2, '0');
  const day = String(moment.getDate()).padStart(2, '0');
  return `${moment.getFullYear()}-${month}-${day}`;
}

/** Days a new challenge stays open by default: a due date of today would close it the same day. */
export const DEFAULT_DEADLINE_DAYS = 7;

/** Local `YYYY-MM-DD` a new challenge is due by default, {@link DEFAULT_DEADLINE_DAYS} after `moment`. */
export function defaultDeadlineDateOf(moment: Date = new Date()): string {
  const due = new Date(moment);
  due.setDate(due.getDate() + DEFAULT_DEADLINE_DAYS);
  return localDateOf(due);
}

/** Why a due date blocks creating or saving, as a `challengeForm.validation` key. */
export type DueDateProblem = '' | 'deadlinePast';

/**
 * Mirrors the engine rule (el equipo del módulo-HU39): the due date is optional and belongs to the attempt, not to
 * the catalog. Empty is always valid and clears it; a new or moved one must lie after `now`.
 * Keeping the loaded deadline is fine even after it passed. The browser reads a `datetime-local`
 * value as local time.
 */
export function dueDateProblem(
  input: string,
  loaded: string | null | undefined,
  now: number = Date.now(),
): DueDateProblem {
  if (!input) {
    return '';
  }
  if (input === toDateTimeLocal(loaded)) {
    return '';
  }
  const time = new Date(input).getTime();
  return Number.isNaN(time) || time <= now ? 'deadlinePast' : '';
}

/** Why an opening date blocks creating or saving, as a `challengeForm.validation` key. */
export type OpensAtProblem = '' | 'opensAfterDeadline';

/**
 * Mirrors the engine rule: the opening date, when there is one, comes before the deadline. A past
 * opening date is not an error; the engine treats it as "opens when published".
 */
export function opensAtProblem(opens: string, deadline: string): OpensAtProblem {
  if (!opens || !deadline) {
    return '';
  }
  const start = new Date(opens).getTime();
  const end = new Date(deadline).getTime();
  return Number.isNaN(start) || Number.isNaN(end) || start < end ? '' : 'opensAfterDeadline';
}

/** Whether an opening date, as the engine sent it, still lies ahead of `now`. */
export function isFutureOpening(
  opensAt: string | null | undefined,
  now: number = Date.now(),
): boolean {
  if (!opensAt) {
    return false;
  }
  const time = new Date(opensAt).getTime();
  return !Number.isNaN(time) && time > now;
}

/**
 * Due date sent on an edit: the loaded value itself while the input still shows it, so seconds
 * the input cannot display are not reported to the engine as a moved deadline.
 */
export function dueDateToSend(input: string, loaded: string | null | undefined): string | null {
  if (!input) {
    return null;
  }
  return loaded && input === toDateTimeLocal(loaded) ? loaded : input;
}

/**
 * Opening date sent on an edit: the loaded value itself while the input still shows it, so the
 * seconds the input cannot display are not reported as a change. Empty clears it.
 */
export function opensAtToSend(input: string, loaded: string | null | undefined): string | null {
  if (!input) {
    return null;
  }
  return loaded && input === toDateTimeLocal(loaded) ? loaded : input;
}

/** Whole number held by a text field, or null while it holds anything else. */
export function wholeNumberOrNull(raw: string): number | null {
  const text = raw.trim();
  return /^\d+$/.test(text) ? Number(text) : null;
}

/** What the advanced settings need to know of the basic fields, as they hold it right now. */
export function settingsContext(
  retries: string,
  approvalThreshold: string,
  baseXp: number | null = null,
  xpRange: XpRange | null = null,
): SettingsContext {
  return {
    retries: wholeNumberOrNull(retries),
    approvalThreshold: wholeNumberOrNull(approvalThreshold),
    baseXp,
    xpRange,
  };
}

/** Key of each difficulty in the Backoffice experience table (PAR-01). */
const XP_KEYS: Record<ChallengeDifficulty, string> = {
  BASIC: 'easy',
  MEDIUM: 'medium',
  ADVANCED: 'hard',
};

/** Experience Backoffice gives for a difficulty, or null when the table does not say. */
export function baseXpFor(
  xpByDifficulty: Readonly<Record<string, number>> | null | undefined,
  difficulty: ChallengeDifficulty,
): number | null {
  const value = xpByDifficulty?.[XP_KEYS[difficulty]];
  return typeof value === 'number' &&
    Number.isSafeInteger(value) &&
    value > 0 &&
    value <= MAX_XP_FOR_HARDEST_DIFFICULTY
    ? value
    : null;
}

/** Use the product ceiling when Backoffice has not provided enough data to determine a range. */
export function xpRangeOrProductDefault(range: XpRange | null | undefined): XpRange {
  return isUsableXpRange(range, MAX_XP_FOR_HARDEST_DIFFICULTY)
    ? range
    : { min: 0, max: MAX_XP_FOR_HARDEST_DIFFICULTY };
}

function isUsableXpRange(range: XpRange | null | undefined, ceiling: number): range is XpRange {
  return (
    range !== null &&
    range !== undefined &&
    Number.isSafeInteger(range.min) &&
    Number.isSafeInteger(range.max) &&
    range.min >= 0 &&
    range.min <= range.max &&
    range.max <= ceiling
  );
}

/**
 * Experience a professor may set for a difficulty. The ranges follow each other: each one ends at
 * the base of the next difficulty, which is where that one starts (easy 0 to the medium base,
 * medium from its base to the hard base, hard from its base to `MAX_XP_FOR_HARDEST_DIFFICULTY`). Null when the
 * table lacks a base the range needs.
 */
export function xpRangeFor(
  xpByDifficulty: Readonly<Record<string, number>> | null | undefined,
  difficulty: ChallengeDifficulty,
): XpRange | null {
  const mediumBase = xpByDifficulty?.[XP_KEYS.MEDIUM];
  const hardBase = xpByDifficulty?.[XP_KEYS.ADVANCED];
  if (
    (typeof mediumBase === 'number' && mediumBase > MAX_XP_FOR_HARDEST_DIFFICULTY) ||
    (typeof hardBase === 'number' && hardBase > MAX_XP_FOR_HARDEST_DIFFICULTY)
  ) {
    return null;
  }
  const medium = baseXpFor(xpByDifficulty, 'MEDIUM');
  const hard = baseXpFor(xpByDifficulty, 'ADVANCED');
  if (medium !== null && hard !== null && medium > hard) return null;
  switch (difficulty) {
    case 'BASIC':
      return medium === null ? null : { min: 0, max: medium };
    case 'MEDIUM':
      if (medium === null || hard === null) return null;
      return { min: medium, max: hard };
    case 'ADVANCED':
      return hard === null ? null : { min: hard, max: MAX_XP_FOR_HARDEST_DIFFICULTY };
  }
}

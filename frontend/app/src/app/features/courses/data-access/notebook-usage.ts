import {
  NotebookInfo,
  NotebookKey,
  NotebookKeySource,
  NotebookLane,
  NotebookPeriod,
} from './notebook.models';

/**
 * What the notebook header counts: the student's own key with no count, the interactions left in
 * the period (of the course, or the daily cap of the own key), or nothing.
 */
export type NotebookCounter =
  | { readonly kind: 'ownKey' }
  | {
      readonly kind: 'interactions';
      /** `COURSE` counts the course interactions; `STUDENT_KEY` the daily cap of the own key. */
      readonly lane: NotebookLane;
      readonly remaining: number;
      readonly limit: number;
      readonly period: NotebookPeriod;
      readonly resetsAt: string | null;
    }
  | { readonly kind: 'none' };

/**
 * Whose limit counts. `usage.lane` says it (4.107.0); a backend before it only tells which key
 * answers.
 * @param info what `GET /` answered, if it did
 * @returns the lane, `COURSE` while nothing says otherwise
 */
export function notebookLane(info: NotebookInfo | undefined): NotebookLane {
  const lane = info?.usage?.lane;
  if (lane) return lane;
  return info?.key?.source === 'student' ? 'STUDENT_KEY' : 'COURSE';
}

/**
 * The counter of the header. `usage` wins, also with the own key (its daily cap); a backend
 * without it still sends the daily questions, which are interactions that start over every day.
 * @param info what `GET /` answered, if it did
 * @param remaining the interactions left as the page keeps them (it counts the last answer)
 * @returns what the header shows
 */
export function notebookCounter(
  info: NotebookInfo | undefined,
  remaining: number | null,
): NotebookCounter {
  if (!info) return { kind: 'none' };
  const lane = notebookLane(info);
  const usage = info.usage;
  if (usage && !usage.unlimited && usage.limit !== null) {
    return {
      kind: 'interactions',
      lane,
      remaining: remaining ?? usage.remaining ?? usage.limit,
      limit: usage.limit,
      period: usage.period,
      resetsAt: usage.resetsAt,
    };
  }
  if (lane === 'STUDENT_KEY') return { kind: 'ownKey' };
  if (usage) return { kind: 'none' };
  if (info.dailyQuota === null || info.dailyQuota === undefined) return { kind: 'none' };
  return {
    kind: 'interactions',
    lane,
    remaining: remaining ?? info.remainingQuestions ?? info.dailyQuota,
    limit: info.dailyQuota,
    period: 'DAILY',
    resetsAt: null,
  };
}

/**
 * The credits the chip shows, exactly as the backend wrote them; `null` hides the chip: the course
 * does not charge credits, or the student answers with their own key.
 * @param info what `GET /` answered, if it did
 * @returns the available credits, or null
 */
export function notebookCredits(info: NotebookInfo | undefined): string | null {
  const credits = info?.credits;
  if (!credits || credits.enforcement === 'OFF' || notebookLane(info) === 'STUDENT_KEY') {
    return null;
  }
  return credits.availableCredits;
}

/** What the notebook says about the student's own key. */
export type NotebookKeyNotice = 'noKey' | 'providerMismatch' | 'noCourseModel' | 'keyFailing';

/**
 * The course allows an own key and the student has none, theirs does not serve the course
 * models, the course has no model for the notebook yet, or the own key they chose is failing.
 * Switched off, the course key chosen on purpose (or no `key`) say nothing.
 * @param key the `key` of `GET /`, if any
 * @returns the notice, or null
 */
export function notebookKeyNotice(key: NotebookKey | undefined): NotebookKeyNotice | null {
  if (!key) return null;
  if (key.reason === 'KEY_FAILING') return 'keyFailing';
  if (key.source === 'student') return null;
  if (key.reason === 'NO_KEY') return 'noKey';
  if (key.reason === 'PROVIDER_MISMATCH') return 'providerMismatch';
  if (key.reason === 'NO_COURSE_MODEL') return 'noCourseModel';
  return null;
}

/**
 * The key the student chose. A backend before the choice only says which key answers, and that
 * one stands for the choice.
 * @param key the `key` of `GET /`, if any
 * @returns the chosen key, the course's while nothing says otherwise
 */
export function notebookKeyChoice(key: NotebookKey | undefined): NotebookKeySource {
  return key?.choice ?? key?.source ?? 'course';
}

/**
 * Interactions a day with the own key in this course. `key.studentDailyLimit` says it whichever key
 * is chosen; without it, `usage.limit` only tells it while the own key answers.
 * @param info what `GET /` answered, if it did
 * @returns the daily cap, or null when nothing tells it
 */
export function notebookStudentDailyLimit(info: NotebookInfo | undefined): number | null {
  const own = info?.key?.studentDailyLimit;
  if (typeof own === 'number') return own;
  if (notebookLane(info) !== 'STUDENT_KEY') return null;
  return info?.usage?.limit ?? null;
}

/** When something starts over, as a sentence takes it: today, tomorrow, a weekday or a date. */
export interface ResetMoment {
  readonly when: 'today' | 'tomorrow' | 'weekday' | 'date';
  /** Weekday name for `weekday`, day and month for `date`; empty otherwise. */
  readonly day: string;
  readonly time: string;
}

const DAY_MS = 24 * 60 * 60 * 1000;

/** Whole local days from the day of `from` to the day of `to`. */
function daysBetween(from: Date, to: Date): number {
  const a = Date.UTC(from.getFullYear(), from.getMonth(), from.getDate());
  const b = Date.UTC(to.getFullYear(), to.getMonth(), to.getDate());
  return Math.round((b - a) / DAY_MS);
}

/**
 * When the interactions start over, in the student's local time. Only the instant the backend
 * sends counts: without one (or with an unreadable one) nothing is said, never a guess.
 * @param resetsAt the instant the backend sent (`resets_at`), if any
 * @param now the current moment
 * @param locale BCP 47 tag of the interface language
 * @returns the parts of "mañana 00:00", "lunes 00:00" or "1 de diciembre", or null
 */
export function resetMoment(
  resetsAt: string | null,
  now: Date,
  locale: string,
): ResetMoment | null {
  const at = resetsAt ? new Date(resetsAt) : null;
  if (!at || Number.isNaN(at.getTime())) return null;
  const time = new Intl.DateTimeFormat(locale, {
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(at);
  const days = daysBetween(now, at);
  if (days <= 0) return { when: 'today', day: '', time };
  if (days === 1) return { when: 'tomorrow', day: '', time };
  if (days < 7) {
    const day = new Intl.DateTimeFormat(locale, { weekday: 'long' }).format(at);
    return { when: 'weekday', day, time };
  }
  const day = new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'long' }).format(at);
  return { when: 'date', day, time };
}

/**
 * Whether an instant is still ahead.
 * @param instant an ISO-8601 instant, or null
 * @param now the current moment
 * @returns true when it is later than now
 */
export function isAhead(instant: string | null, now: Date): boolean {
  if (!instant) return false;
  const at = new Date(instant).getTime();
  return !Number.isNaN(at) && at > now.getTime();
}

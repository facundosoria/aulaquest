import { ArcadeTone } from '@2026-p4-fe/ui';

import type { I18nPort } from '../../../../../core/i18n';

import { RiskLevel, StudentActivitySummary } from '../../../data-access/reports.models';
import { riskLevelLabel } from '../../../data-access/risk-labels';

import { StudentIdentity, riskTrendOf, sortStudentsByUrgency } from './teacher-panel.models';

/**
 * Students who need attention (teacher panel, HU12): who the teacher should look at first and why,
 * worked out only from what the panel already carries. Everything here is a pure function, so the
 * rule is tested without a TestBed in `teacher-panel.attention.spec.ts`.
 *
 * The rule, in one place:
 *
 * 1. A student is listed when at least one reason applies: the risk got worse since the previous
 *    computation, no activity for `YELLOW_INACTIVITY_DAYS` days or more, the lives ran out, or
 *    the classifier reported a high failure rate. A student at high risk with none of them (a
 *    factor this screen does not know yet) is still listed, as plain "high risk".
 * 2. The days are the ones of the backend classifier (`AcademicRiskClassifier`), so this block and
 *    the summary cards say the same: from 5 to 10 days is the inactivity of a medium risk, more
 *    than 10 the one of a high risk.
 * 3. Every reason has a weight (`ATTENTION_WEIGHTS`) and the urgency of a student is the sum of the
 *    weights of their reasons, so two problems outrank one. A risk that got worse weighs the most;
 *    then the signals the classifier reads as high risk (long inactivity, a failure rate over
 *    60 %, no lives), which always outweigh the ones of a medium risk (5 to 10 days, 40 to 60 %).
 * 4. The list goes from the highest urgency down. A tie keeps the order of the student table: the
 *    most severe risk first and, inside a level, whoever has been inactive the longest.
 * 5. The sentence shown is the heaviest reason of the student; the others are only counted.
 *
 * Two things are left out on purpose. A student who never acted and is at low risk, or whose risk
 * was not computed yet, is someone who has just enrolled, not someone to chase: "never active"
 * only counts with a medium or high risk, or with an inactivity factor. And the lives count only when the student is out of them now: the balance
 * of the bank is 0 or, when the panel carries no balance, the classifier says so. `livesExhausted`
 * is never read: it counts lives spent (backend `ReadModelProjectorImpl.countLives`), not times
 * without lives, so it is neither a reason nor a number a sentence could say.
 */

/**
 * Days without activity from which a student needs attention. It mirrors the default of
 * `reporting.risk.yellow-inactivity-days` (backend `RiskProperties`): the inactivity of a medium
 * risk starts here.
 */
export const YELLOW_INACTIVITY_DAYS = 5;

/**
 * Days without activity above which the inactivity is a long one. It mirrors the default of
 * `reporting.risk.red-inactivity-days` (backend `RiskProperties`): more than these days, even by
 * a minute, is the inactivity of a high risk; exactly these days still is the one of a medium risk.
 */
export const RED_INACTIVITY_DAYS = 10;

/** Students the attention block lists at most; the table lists every student. */
export const ATTENTION_LIST_SIZE = 8;

/** Weight of every reason in the urgency of a student. */
export const ATTENTION_WEIGHTS = {
  riskWorsened: 40,
  longInactivity: 35,
  severeFailureRate: 30,
  livesExhausted: 25,
  neverActive: 25,
  inactivity: 20,
  highRisk: 20,
  highFailureRate: 15,
} as const;

/** Risk factors of the backend classifier (AcademicRiskClassifier) this rule reads. */
const SEVERE_FAILURE_RATE_FACTOR = 'FAILURE_RATE_GT_60';
const HIGH_FAILURE_RATE_FACTOR = 'FAILURE_RATE_40_TO_60';
const LIVES_EXHAUSTED_FACTOR = 'LIVES_EXHAUSTED';
const INACTIVITY_FACTOR_PREFIX = 'INACTIVITY_';

const MILLISECONDS_PER_DAY = 86_400_000;

/** Why a student needs attention, with the data its sentence says. */
export type AttentionReason =
  | { kind: 'riskWorsened'; weight: number; from: RiskLevel; to: RiskLevel }
  | { kind: 'inactive'; weight: number; days: number }
  | { kind: 'neverActive'; weight: number }
  | { kind: 'livesExhausted'; weight: number }
  | { kind: 'failureRate'; weight: number; severe: boolean }
  | { kind: 'highRisk'; weight: number };

/** A student who needs attention: the reasons, the heaviest first, and their summed urgency. */
export interface AttentionItem<T extends StudentActivitySummary = StudentActivitySummary> {
  student: T;
  reasons: AttentionReason[];
  score: number;
}

/**
 * Whole days since the last activity of a student. Null when the student never acted or the
 * instant cannot be read: an unknown date is not counted as inactivity. An instant in the future
 * (clocks that disagree) counts as today.
 *
 * @param lastActivityAt ISO instant of the last activity, or null
 * @param now current instant, in milliseconds
 */
export function daysWithoutActivity(lastActivityAt: string | null, now: number): number | null {
  if (!lastActivityAt) {
    return null;
  }
  const time = Date.parse(lastActivityAt);
  if (Number.isNaN(time)) {
    return null;
  }
  return Math.max(0, Math.floor((now - time) / MILLISECONDS_PER_DAY));
}

/** The risk factors of a student as a set of codes; empty without factors. */
function factorCodes(raw: string | null): Set<string> {
  return new Set(
    (raw ?? '')
      .split(',')
      .map(code => code.trim())
      .filter(code => code !== ''),
  );
}

/**
 * Whether the student is out of lives now. The balance of the bank decides when the panel carries
 * one: 0 (or less) is out, any life left is not, whatever the classifier said when it last ran.
 * Without a balance, the classifier factor is the only word there is.
 */
function isOutOfLives(student: StudentActivitySummary, factors: ReadonlySet<string>): boolean {
  const balance: unknown = student.currentLives;
  return typeof balance === 'number' && Number.isFinite(balance)
    ? balance <= 0
    : factors.has(LIVES_EXHAUSTED_FACTOR);
}

/**
 * Milliseconds since the last activity of a student, or null when it cannot be read. The backend
 * classifier compares exact durations, so the "more than 10 days" of a long inactivity is told
 * from this and not from the whole days the sentence says.
 */
function timeWithoutActivity(lastActivityAt: string, now: number): number | null {
  const time = Date.parse(lastActivityAt);
  return Number.isNaN(time) ? null : Math.max(0, now - time);
}

/**
 * Every reason a student needs attention for, the heaviest first. Empty when none applies.
 *
 * @param student student as the panel lists them
 * @param now current instant, in milliseconds
 */
export function attentionReasonsOf(
  student: StudentActivitySummary,
  now: number,
): AttentionReason[] {
  const reasons: AttentionReason[] = [];
  const factors = factorCodes(student.riskFactors);

  // A null level on either side reads as "first measurement", never as a risk that got worse.
  if (riskTrendOf(student) === 'WORSENED' && student.previousRiskLevel && student.riskLevel) {
    reasons.push({
      kind: 'riskWorsened',
      weight: ATTENTION_WEIGHTS.riskWorsened,
      from: student.previousRiskLevel,
      to: student.riskLevel,
    });
  }

  if (!student.lastActivityAt) {
    const flaggedInactive = [...factors].some(code => code.startsWith(INACTIVITY_FACTOR_PREFIX));
    const atRisk = student.riskLevel === 'YELLOW' || student.riskLevel === 'RED';
    // Never active at low risk, or with no risk computed yet (a null level is a first measurement),
    // is a student who has just enrolled.
    if (atRisk || flaggedInactive) {
      reasons.push({ kind: 'neverActive', weight: ATTENTION_WEIGHTS.neverActive });
    }
  } else {
    const elapsed = timeWithoutActivity(student.lastActivityAt, now);
    const days = daysWithoutActivity(student.lastActivityAt, now);
    if (elapsed !== null && days !== null && days >= YELLOW_INACTIVITY_DAYS) {
      reasons.push({
        kind: 'inactive',
        // As the classifier: strictly more than the days of a high risk, to the millisecond.
        weight:
          elapsed > RED_INACTIVITY_DAYS * MILLISECONDS_PER_DAY
            ? ATTENTION_WEIGHTS.longInactivity
            : ATTENTION_WEIGHTS.inactivity,
        days,
      });
    }
  }

  if (factors.has(SEVERE_FAILURE_RATE_FACTOR)) {
    reasons.push({
      kind: 'failureRate',
      weight: ATTENTION_WEIGHTS.severeFailureRate,
      severe: true,
    });
  } else if (factors.has(HIGH_FAILURE_RATE_FACTOR)) {
    reasons.push({ kind: 'failureRate', weight: ATTENTION_WEIGHTS.highFailureRate, severe: false });
  }

  if (isOutOfLives(student, factors)) {
    reasons.push({ kind: 'livesExhausted', weight: ATTENTION_WEIGHTS.livesExhausted });
  }

  if (reasons.length === 0 && student.riskLevel === 'RED') {
    reasons.push({ kind: 'highRisk', weight: ATTENTION_WEIGHTS.highRisk });
  }

  // Stable: reasons of the same weight keep the order they were found in.
  return reasons.sort((a, b) => b.weight - a.weight);
}

/**
 * The students who need attention, the most urgent first (see the rule at the top of the file).
 * It does not mutate the given list.
 *
 * @param students students as the panel lists them
 * @param now current instant, in milliseconds
 */
export function studentsNeedingAttention<T extends StudentActivitySummary>(
  students: readonly T[],
  now: number,
): AttentionItem<T>[] {
  return sortStudentsByUrgency(students)
    .map(student => {
      const reasons = attentionReasonsOf(student, now);
      return { student, reasons, score: reasons.reduce((sum, reason) => sum + reason.weight, 0) };
    })
    .filter(item => item.reasons.length > 0)
    .sort((a, b) => b.score - a.score);
}

/** Dictionary prefix of the attention block. */
const KEY = 'admin.teacherPanel.attention';

/** The sentence of one reason, in the active language. */
function reasonSentence(reason: AttentionReason, i18n: I18nPort): string {
  switch (reason.kind) {
    case 'riskWorsened':
      return i18n.t(`${KEY}.reasons.riskWorsened`, {
        from: riskLevelLabel(reason.from, i18n),
        to: riskLevelLabel(reason.to, i18n),
      });
    case 'inactive':
      return i18n.t(`${KEY}.reasons.inactive`, { days: reason.days });
    case 'neverActive':
      return i18n.t(`${KEY}.reasons.neverActive`);
    case 'livesExhausted':
      return i18n.t(`${KEY}.reasons.livesExhausted`);
    case 'failureRate':
      return i18n.t(`${KEY}.reasons.${reason.severe ? 'failureRateSevere' : 'failureRateHigh'}`);
    case 'highRisk':
      return i18n.t(`${KEY}.reasons.highRisk`);
  }
}

/**
 * Why a student needs attention, in one sentence: the heaviest reason, followed by how many more
 * there are. Never a code.
 *
 * @param item student with their reasons, as `studentsNeedingAttention` returns them
 * @param i18n translation port
 */
export function attentionSentence(item: Pick<AttentionItem, 'reasons'>, i18n: I18nPort): string {
  const [main, ...others] = item.reasons;
  if (!main) {
    return '';
  }
  const sentence = reasonSentence(main, i18n);
  if (others.length === 0) {
    return sentence;
  }
  const more =
    others.length === 1
      ? i18n.t(`${KEY}.moreReasonsOne`)
      : i18n.t(`${KEY}.moreReasonsMany`, { count: others.length });
  return `${sentence} ${more}`;
}

/** Tone of the risk badge of a row; a student without risk is neutral. */
const RISK_TONES: Readonly<Record<RiskLevel, ArcadeTone>> = {
  RED: 'danger',
  YELLOW: 'gold',
  GREEN: 'success',
};

/** One row of the attention block, with everything it prints already worked out. */
export interface AttentionRowView {
  /** Id of the row of the student table this row opens the detail of. */
  id: string;
  /** Name of the account, or a notice that the account is unknown. Never the student id. */
  name: string;
  /**
   * Course of the row, by its name, on the panel of the whole platform: a student has a row per
   * course there, so the name alone would repeat. Empty inside one course, where it goes unsaid.
   */
  course: string;
  /** Why the student needs attention, in one sentence. */
  sentence: string;
  /** Risk in words, or empty when it has not been computed yet. */
  riskWords: string;
  riskTone: ArcadeTone;
}

/**
 * Rows of the attention block, in the order given.
 *
 * @param items students who need attention
 * @param identities users directory indexed by account id
 * @param i18n translation port
 * @param rowIdOf id of the table row of a student (the student, or the course and the student)
 * @param courseOf course of a student in words, on the panel of the platform; empty by default
 */
export function toAttentionRows<T extends StudentActivitySummary>(
  items: readonly AttentionItem<T>[],
  identities: ReadonlyMap<string, StudentIdentity>,
  i18n: I18nPort,
  rowIdOf: (student: T) => string,
  courseOf: (student: T) => string = () => '',
): AttentionRowView[] {
  return items.map(item => {
    const name = identities.get(item.student.studentId)?.name ?? '';
    // A level this screen does not know has no words and no tone of its own.
    const level = item.student.riskLevel;
    const known = level !== null && Object.hasOwn(RISK_TONES, level);
    return {
      id: rowIdOf(item.student),
      name: name === '' ? i18n.t('admin.teacherPanel.unknownStudent') : name,
      course: courseOf(item.student),
      sentence: attentionSentence(item, i18n),
      riskWords: known ? riskLevelLabel(level, i18n) : '',
      riskTone: known ? RISK_TONES[level] : 'neutral',
    };
  });
}

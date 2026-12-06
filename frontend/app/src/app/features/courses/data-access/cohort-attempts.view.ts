import { GenericIconName } from '@2026-p4-fe/ui';

import { MyAttemptAction, myAttemptAction } from '../../challenges/data-access/my-attempts.models';

import { CourseGradeChallenge, GradeCellState } from './cohort-grades.models';
import { formatGradeScore, gradeCellState } from './cohort-grades.view';

/** Tone of the status chip of a row; the chip always states the state in words too. */
export type AttemptStatusTone = 'success' | 'danger' | 'gold' | 'primary' | 'neutral';

/** Nothing was graded yet: the score is neutral, not a failure. */
export type AttemptScoreState = 'passed' | 'failed' | 'neutral';

/**
 * One challenge of the student's history, already in words and primitives, so the table and the
 * cards of the screen render the same data with the same actions and in the same order.
 */
export interface ChallengeAttemptRow {
  challengeId: string;
  title: string;
  /** Semantic icon of the modality; `null` when Motor did not report one. */
  icon: GenericIconName | null;
  typeLabel: string | null;
  mandatoryLabel: string | null;
  /** Modality and obligatoriness in one line, e.g. "Práctico · Obligatorio". */
  meta: string;
  state: GradeCellState;
  stateLabel: string;
  statusTone: AttemptStatusTone;
  /** Score Motor counts for the grade; `null` while nothing counts yet. */
  scoreLabel: string | null;
  scoreState: AttemptScoreState;
  bestScoreLabel: string | null;
  /** The threshold this challenge approves with, in words. */
  thresholdLabel: string | null;
  attemptsLabel: string | null;
  attemptCount: number;
  /** Date and time of the newest attempt, in the platform format (SYS-02/03/04). */
  lastSubmissionLabel: string | null;
  /** "Intento 2", the attempt the screen opens next. */
  lastAttemptTitle: string | null;
  durationLabel: string | null;
  xpLabel: string | null;
  coinsLabel: string | null;
  /** The one action the student can take now, or `null` when nothing is pending on them. */
  action: MyAttemptAction | null;
  actionLabel: string | null;
}

/** Texts the projection needs; the caller resolves them, so this layer never reads dictionaries. */
export interface ChallengeAttemptTexts {
  /** Translator of the `courses.grades.*` keys. */
  t: (key: string, params?: Record<string, string | number>) => string;
  locale: string;
  /** SYS-02/03/04 date and time of an instant, e.g. `20/10/2026 14:30`. */
  dateTime: (value: string) => string;
}

const STATE_TONES: Record<GradeCellState, AttemptStatusTone> = {
  passed: 'success',
  failed: 'danger',
  pendingCorrection: 'gold',
  inProgress: 'primary',
  notStarted: 'neutral',
};

/** Joins the meaningful parts of a line, e.g. the modality and the obligatoriness. */
function summaryLine(parts: (string | null)[]): string {
  return parts.filter((part): part is string => part !== null && part.length > 0).join(' · ');
}

/** Duration elapsed, in the platform wording; `null` when Motor did not report it. */
export function formatAttemptDuration(
  durationMinutes: number | null | undefined,
  resolutionSeconds: number | null | undefined,
  t: (key: string, params?: Record<string, string | number>) => string,
): string | null {
  const totalSeconds =
    resolutionSeconds ??
    (durationMinutes !== null && durationMinutes !== undefined ? durationMinutes * 60 : null);
  if (totalSeconds === null || totalSeconds < 0) {
    return null;
  }
  if (totalSeconds < 60) {
    return t('courses.grades.breakdown.durationFormat.underMinute');
  }
  const totalMinutes = Math.floor(totalSeconds / 60);
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  if (hours > 0) {
    return t('courses.grades.breakdown.durationFormat.hoursAndMinutes', { hours, minutes });
  }
  return t('courses.grades.breakdown.durationFormat.minutes', { count: totalMinutes });
}

/**
 * Projects Motor's challenges to the rows of the student's attempts screen. Motor names the
 * attempt that counts; while nothing counts yet (in progress, pending correction) the newest
 * attempt is the one the student continues or reviews.
 *
 * @param challenges challenges with their attempt history, in roadmap order
 * @param texts translator, locale and platform date format
 * @param fallbackThreshold course threshold, used when the challenge does not state its own
 */
export function challengeAttemptRows(
  challenges: readonly CourseGradeChallenge[],
  texts: ChallengeAttemptTexts,
  fallbackThreshold = 60,
): ChallengeAttemptRow[] {
  const { t, locale } = texts;
  return challenges.map(challenge => {
    const contentType = challenge.contentType;
    const practical = contentType === 'PRACTICAL';
    const theoretical = contentType === 'THEORETICAL';
    const state = gradeCellState(challenge);
    const countedIndex = challenge.attempts.findIndex(
      attempt => attempt.attemptId === challenge.countedAttemptId,
    );
    // Motor names the counted attempt; without one, the newest is what the student opens next.
    const target =
      challenge.attempts[countedIndex >= 0 ? countedIndex : challenge.attempts.length - 1] ?? null;
    const attemptsUsed = challenge.attemptsUsed ?? challenge.attempts.length;
    const attemptsLeft = challenge.attemptsLeft ?? 0;
    const totalAttempts = attemptsUsed + attemptsLeft;
    const typeLabel = contentType ? t('courses.grades.breakdown.type.' + contentType) : null;
    const mandatoryLabel =
      challenge.mandatory === null
        ? null
        : t(
            challenge.mandatory
              ? 'courses.grades.breakdown.mandatory'
              : 'courses.grades.breakdown.optional',
          );
    const title = challenge.title?.trim() ?? '';
    const action = target
      ? myAttemptAction({
          challengeId: challenge.challengeId,
          type: contentType,
          detail: target,
        })
      : null;
    const xpAmount = challenge.xpReward ?? challenge.xp ?? null;
    const coinsAmount = challenge.coinsReward ?? challenge.coins ?? null;
    return {
      challengeId: challenge.challengeId,
      title: title.length > 0 ? title : challenge.challengeId,
      icon: practical ? 'swords' : theoretical ? 'book' : null,
      typeLabel,
      mandatoryLabel,
      meta: summaryLine([typeLabel, mandatoryLabel]),
      state,
      stateLabel: t('courses.grades.cell.' + state),
      statusTone: STATE_TONES[state],
      scoreLabel: formatGradeScore(challenge.countedScore, locale),
      scoreState: state === 'passed' ? 'passed' : state === 'failed' ? 'failed' : 'neutral',
      bestScoreLabel: formatGradeScore(challenge.bestScore, locale),
      thresholdLabel: t('courses.grades.breakdown.threshold', {
        threshold: challenge.approvalThreshold ?? fallbackThreshold,
      }),
      attemptsLabel:
        totalAttempts > 0
          ? t('courses.grades.breakdown.attemptsProgress', {
              used: attemptsUsed,
              total: totalAttempts,
            })
          : null,
      attemptCount: challenge.attempts.length,
      lastSubmissionLabel: target?.submittedAt ? texts.dateTime(target.submittedAt) : null,
      lastAttemptTitle: target
        ? target.attemptNumber === null
          ? t('courses.grades.breakdown.attemptOther')
          : t('courses.grades.breakdown.attempt', { number: target.attemptNumber })
        : null,
      durationLabel: target
        ? formatAttemptDuration(target.durationMinutes, target.resolutionDurationSeconds, t)
        : null,
      xpLabel:
        xpAmount !== null && xpAmount > 0
          ? t('courses.grades.breakdown.rewards.xp', { amount: xpAmount })
          : null,
      coinsLabel:
        coinsAmount !== null && coinsAmount > 0
          ? t('courses.grades.breakdown.rewards.coins', { amount: coinsAmount })
          : null,
      action,
      actionLabel: action ? t(action.key) : null,
    };
  });
}

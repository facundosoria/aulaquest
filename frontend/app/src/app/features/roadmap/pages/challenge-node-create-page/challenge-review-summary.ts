import type { GenericDataItem, Tone } from '@2026-p4-fe/ui';

import { formatPlatformNumber } from '../../../../core/format/regional-format';
import type { I18nParams } from '../../../../core/i18n';
import type { ChallengeSettings } from '../../../challenges/types/challenge-settings';
import type { TheoryItemType } from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';
import type { QuizSelection } from '../../../challenges/theoretical-challenges/ui/quiz-composer/quiz-composer.models';

/** Looks a text up in the active language. */
export type ReviewTranslate = (key: string, params?: I18nParams) => string;

/** How many questions of one type the quiz holds. */
export interface QuestionTypeCount {
  type: TheoryItemType;
  count: number;
}

/** Where the content of the challenge stands, as the review step tells it. */
export type ReviewContentState =
  'configured' | 'invalid' | 'empty' | 'generated' | 'unsaved' | 'notGenerated';

/** The figures of the quiz the content status is told with. */
export interface ReviewContentFigures {
  state: ReviewContentState;
  /** Questions in the quiz. */
  count: number;
  /** Questions each student draws, or null when every student gets them all. */
  draw: number | null;
  /** The points one student can score, already formatted. */
  total: string;
}

/** The content status, ready for a `GenericBadge` chip and its detail beside it. */
export interface ReviewContentStatus {
  label: string;
  detail: string;
  tone: Extract<Tone, 'success' | 'gold' | 'neutral'>;
}

const CONTENT_KEY = 'challengeNodeCreate.review.content';
const RULES_KEY = 'challengeNodeCreate.review.rules';

const CONTENT_TONE: Record<ReviewContentState, ReviewContentStatus['tone']> = {
  configured: 'success',
  generated: 'success',
  invalid: 'gold',
  unsaved: 'gold',
  empty: 'neutral',
  notGenerated: 'neutral',
};

/**
 * The chip colour of each question type, by family: choosing, writing an answer, relating or
 * ordering, and numbers. Never red, which reads as an error; the chip always says its type, so the
 * colour is never the only cue.
 */
const QUESTION_TYPE_TONE: Record<
  TheoryItemType,
  Extract<Tone, 'primary' | 'secondary' | 'gold' | 'success'>
> = {
  MULTIPLE_CHOICE: 'primary',
  TRUE_FALSE: 'primary',
  CALCULATED_MULTIPLE_CHOICE: 'primary',
  SHORT_ANSWER: 'secondary',
  MISSING_WORD: 'secondary',
  CLOZE: 'secondary',
  OPEN_ANSWER: 'secondary',
  MATCHING: 'gold',
  RANDOM_MATCHING: 'gold',
  ORDERING: 'gold',
  DRAG_AND_DROP_MARKERS: 'gold',
  DRAG_AND_DROP_IMAGE: 'gold',
  NUMERIC: 'success',
  CALCULATED: 'success',
  CALCULATED_SIMPLE: 'success',
};

/** The chip colour of a question type. */
export function questionTypeTone(type: TheoryItemType): Tone {
  return QUESTION_TYPE_TONE[type];
}

/**
 * Counts the questions of a quiz by type, the most used first; ties keep the order the types first
 * appear in, so the summary reads like the quiz.
 */
export function countQuestionTypes(selection: readonly QuizSelection[]): QuestionTypeCount[] {
  const counts = new Map<TheoryItemType, number>();
  for (const question of selection) {
    const type = question.kind === 'draft' ? question.type : question.item.type;
    counts.set(type, (counts.get(type) ?? 0) + 1);
  }
  // `sort` is stable, so equal counts stay in the order the map met them.
  return [...counts]
    .map(([type, count]) => ({ type, count }))
    .sort((left, right) => right.count - left.count);
}

/** Points kept in cents, shown without the decimals a whole score does not need ("100", "87,5"). */
export function formatReviewPoints(cents: number, locale?: string | null): string {
  return formatPlatformNumber(cents / 100, '1.0-2', locale);
}

/** The content status: its state, its figures, and the tone they are told in. */
export function reviewContentStatus(
  t: ReviewTranslate,
  figures: ReviewContentFigures,
): ReviewContentStatus {
  const { state, count, draw, total } = figures;
  const key = `${CONTENT_KEY}.${state}`;
  let detail: string;
  if (state !== 'configured') detail = t(`${key}.detail`);
  else if (draw !== null)
    detail = t(`${key}.${count === 1 ? 'detailDrawOne' : 'detailDraw'}`, { draw, count, total });
  else if (count === 1) detail = t(`${key}.detailOne`, { total });
  else detail = t(`${key}.detail`, { count, total });
  return { label: t(`${key}.label`), detail, tone: CONTENT_TONE[state] };
}

/** Time per attempt: none, or its minutes and what happens when they run out. */
export function reviewTimeLimit(settings: ChallengeSettings, t: ReviewTranslate): string {
  if (!settings.timeLimitMinutes) return t('challengeNodeCreate.review.noLimit');
  const time = t('challengeNodeCreate.review.minutes', { count: settings.timeLimitMinutes });
  if (!settings.onTimeLimit) return time;
  return t(`${RULES_KEY}.timeWithAction`, {
    time,
    action: t(`${RULES_KEY}.onTimeLimit.${settings.onTimeLimit}`),
  });
}

/**
 * The grading rules of the challenge. Who grades is always told; the rest only when it applies: the
 * counted attempt, its wait and the retry penalty need a second attempt, and late work only when it is
 * not simply accepted, so the card does not read as the whole settings form.
 */
export function reviewRuleRows(
  settings: ChallengeSettings,
  retries: number | null,
  t: ReviewTranslate,
): GenericDataItem[] {
  const rows: GenericDataItem[] = [
    {
      label: t(`${RULES_KEY}.grading`),
      value: t(`challengeSettings.options.gradingMode.${settings.gradingMode}`),
    },
  ];
  if (retries !== null && retries > 0) {
    const attempt = t(`challengeSettings.options.countedAttempt.${settings.countedAttempt}`);
    rows.push({
      label: t(`${RULES_KEY}.countedAttempt`),
      value:
        settings.cooldownMinutes > 0
          ? t(`${RULES_KEY}.withCooldown`, { attempt, minutes: settings.cooldownMinutes })
          : attempt,
    });
    if (settings.retryPenaltyPercent > 0) {
      rows.push({
        label: t(`${RULES_KEY}.retryPenalty`),
        value: t(`${RULES_KEY}.percentOff`, { percent: settings.retryPenaltyPercent }),
      });
    }
  }
  if (settings.latePolicy === 'REJECT') {
    rows.push({ label: t(`${RULES_KEY}.late`), value: t(`${RULES_KEY}.lateReject`) });
  } else if (settings.latePolicy === 'ACCEPT_WITH_PENALTY') {
    rows.push({
      label: t(`${RULES_KEY}.late`),
      value: t(`${RULES_KEY}.latePenalty`, { percent: settings.latePenaltyPercent ?? 0 }),
    });
  }
  return rows;
}

/** Read-only settings of a linked challenge, using the same translations and threshold rule as Rules. */
export function reviewInheritedRuleRows(
  settings: ChallengeSettings,
  approvalThreshold: string,
  t: ReviewTranslate,
): GenericDataItem[] {
  return [
    {
      label: t('challengeNodeCreate.scope.approval'),
      value: t(
        settings.thresholdInclusive
          ? 'challengeCreate.rules.thresholdAtLeast'
          : 'challengeCreate.rules.thresholdOver',
        { value: approvalThreshold },
      ),
    },
    {
      label: t('challengeNodeCreate.scope.rounding'),
      value: t('challengeSettings.options.scoreRounding.' + settings.scoreRounding),
    },
    {
      label: t('challengeNodeCreate.scope.grading'),
      value: t('challengeSettings.options.gradingMode.' + settings.gradingMode),
    },
    {
      label: t('challengeNodeCreate.scope.timeout'),
      value: settings.onTimeLimit
        ? t('challengeSettings.options.onTimeLimit.' + settings.onTimeLimit)
        : t('challengeNodeCreate.review.none'),
    },
    { label: t('challengeNodeCreate.scope.maxItems'), value: settings.maxItemsPerAttempt ?? '—' },
    { label: t('challengeNodeCreate.scope.coins'), value: settings.coins ?? '—' },
  ];
}

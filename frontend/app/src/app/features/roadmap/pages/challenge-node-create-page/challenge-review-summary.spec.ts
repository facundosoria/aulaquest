import { describe, expect, it } from 'vitest';

import type { I18nParams } from '../../../../core/i18n';
import {
  CHALLENGE_SETTINGS_DEFAULTS,
  type ChallengeSettings,
} from '../../../challenges/types/challenge-settings';
import {
  THEORY_ITEM_TYPES,
  type TheoryItemBase,
} from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';
import type { QuizSelection } from '../../../challenges/theoretical-challenges/ui/quiz-composer/quiz-composer.models';
import {
  countQuestionTypes,
  formatReviewPoints,
  questionTypeTone,
  reviewContentStatus,
  reviewInheritedRuleRows,
  reviewRuleRows,
  reviewTimeLimit,
} from './challenge-review-summary';

/** Echoes the key and its params, so each case pins which text is asked for and with what. */
const t = (key: string, params?: I18nParams): string =>
  params ? `${key} ${JSON.stringify(params)}` : key;

const draft = (type: string): QuizSelection =>
  ({ kind: 'draft', key: type, type, request: {} }) as unknown as QuizSelection;

const bank = (type: string): QuizSelection =>
  ({ kind: 'bank', key: type, item: { type } as TheoryItemBase }) as unknown as QuizSelection;

const settings = (changes: Partial<ChallengeSettings> = {}): ChallengeSettings => ({
  ...CHALLENGE_SETTINGS_DEFAULTS,
  ...changes,
});

describe('countQuestionTypes', () => {
  it('counts bank and draft questions by type, the most used first', () => {
    const counts = countQuestionTypes([
      draft('TRUE_FALSE'),
      bank('MULTIPLE_CHOICE'),
      draft('MULTIPLE_CHOICE'),
      bank('OPEN_ANSWER'),
      bank('MULTIPLE_CHOICE'),
    ]);

    expect(counts).toEqual([
      { type: 'MULTIPLE_CHOICE', count: 3 },
      { type: 'TRUE_FALSE', count: 1 },
      { type: 'OPEN_ANSWER', count: 1 },
    ]);
  });

  it('gives nothing for an empty quiz', () => {
    expect(countQuestionTypes([])).toEqual([]);
  });
});

describe('questionTypeTone', () => {
  it('colours each question type by its family, the same family always alike', () => {
    expect(questionTypeTone('MULTIPLE_CHOICE')).toBe('primary');
    expect(questionTypeTone('TRUE_FALSE')).toBe('primary');
    expect(questionTypeTone('MISSING_WORD')).toBe('secondary');
    expect(questionTypeTone('OPEN_ANSWER')).toBe('secondary');
    expect(questionTypeTone('ORDERING')).toBe('gold');
    expect(questionTypeTone('DRAG_AND_DROP_IMAGE')).toBe('gold');
    expect(questionTypeTone('NUMERIC')).toBe('success');
    expect(questionTypeTone('CALCULATED')).toBe('success');
  });

  it('gives every known type a tone, and never the red of an error', () => {
    for (const type of THEORY_ITEM_TYPES) {
      expect(['primary', 'secondary', 'gold', 'success']).toContain(questionTypeTone(type));
    }
  });
});

describe('formatReviewPoints', () => {
  it('drops the decimals a whole score does not need', () => {
    expect(formatReviewPoints(10000)).toBe('100');
    expect(formatReviewPoints(8750)).toBe('87,5');
    expect(formatReviewPoints(876)).toBe('8,76');
  });
});

describe('reviewContentStatus', () => {
  const key = 'challengeNodeCreate.review.content';

  it('says a configured quiz of one question in the singular', () => {
    const status = reviewContentStatus(t, {
      state: 'configured',
      count: 1,
      draw: null,
      total: '100',
    });

    expect(status.label).toBe(`${key}.configured.label`);
    expect(status.detail).toBe(`${key}.configured.detailOne {"total":"100"}`);
    expect(status.tone).toBe('success');
  });

  it('says a configured quiz of several questions in the plural', () => {
    const status = reviewContentStatus(t, {
      state: 'configured',
      count: 4,
      draw: null,
      total: '100',
    });

    expect(status.detail).toBe(`${key}.configured.detail {"count":4,"total":"100"}`);
  });

  it('says how many questions each student draws', () => {
    const status = reviewContentStatus(t, {
      state: 'configured',
      count: 12,
      draw: 5,
      total: '100',
    });

    expect(status.detail).toBe(`${key}.configured.detailDraw {"draw":5,"count":12,"total":"100"}`);
  });

  it('warns in gold while the content is unfinished and stays neutral while there is none', () => {
    expect(reviewContentStatus(t, { state: 'invalid', count: 2, draw: null, total: '' }).tone).toBe(
      'gold',
    );
    expect(reviewContentStatus(t, { state: 'unsaved', count: 0, draw: null, total: '' }).tone).toBe(
      'gold',
    );
    expect(reviewContentStatus(t, { state: 'empty', count: 0, draw: null, total: '' })).toEqual({
      label: `${key}.empty.label`,
      detail: `${key}.empty.detail`,
      tone: 'neutral',
    });
    expect(
      reviewContentStatus(t, { state: 'generated', count: 0, draw: null, total: '' }).tone,
    ).toBe('success');
  });
});

describe('reviewTimeLimit', () => {
  it('says there is no limit when there is none', () => {
    expect(reviewTimeLimit(settings(), t)).toBe('challengeNodeCreate.review.noLimit');
  });

  it('says the minutes and what happens when they run out', () => {
    expect(reviewTimeLimit(settings({ timeLimitMinutes: 30, onTimeLimit: 'SUBMIT' }), t)).toBe(
      'challengeNodeCreate.review.rules.timeWithAction {"time":"challengeNodeCreate.review.minutes {\\"count\\":30}","action":"challengeNodeCreate.review.rules.onTimeLimit.SUBMIT"}',
    );
  });

  it('says only the minutes when no action is set', () => {
    expect(reviewTimeLimit(settings({ timeLimitMinutes: 45 }), t)).toBe(
      'challengeNodeCreate.review.minutes {"count":45}',
    );
  });
});

describe('reviewRuleRows', () => {
  const labels = (rows: { label: string }[]): string[] => rows.map(row => row.label);
  const rules = 'challengeNodeCreate.review.rules';

  it('always says who grades, and nothing about retries with a single attempt', () => {
    const rows = reviewRuleRows(settings({ retryPenaltyPercent: 20, cooldownMinutes: 10 }), 0, t);

    expect(rows).toEqual([
      {
        label: `${rules}.grading`,
        value: 'challengeSettings.options.gradingMode.AUTOMATIC',
      },
    ]);
  });

  it('says which attempt counts once there are retries, with the wait between them', () => {
    const rows = reviewRuleRows(settings({ countedAttempt: 'LAST', cooldownMinutes: 10 }), 2, t);

    expect(rows[1]).toEqual({
      label: `${rules}.countedAttempt`,
      value: `${rules}.withCooldown {"attempt":"challengeSettings.options.countedAttempt.LAST","minutes":10}`,
    });
  });

  it('says the counted attempt alone when there is no wait', () => {
    const rows = reviewRuleRows(settings(), 1, t);

    expect(rows[1]?.value).toBe('challengeSettings.options.countedAttempt.BEST');
    expect(labels(rows)).not.toContain(`${rules}.retryPenalty`);
  });

  it('shows the retry penalty only when there is one', () => {
    const rows = reviewRuleRows(settings({ retryPenaltyPercent: 10 }), 2, t);

    expect(rows).toContainEqual({
      label: `${rules}.retryPenalty`,
      value: `${rules}.percentOff {"percent":10}`,
    });
  });

  it('shows the late policy only when it is not the standard acceptance', () => {
    expect(labels(reviewRuleRows(settings(), 0, t))).not.toContain(`${rules}.late`);

    expect(reviewRuleRows(settings({ latePolicy: 'REJECT' }), 0, t)).toContainEqual({
      label: `${rules}.late`,
      value: `${rules}.lateReject`,
    });
    expect(
      reviewRuleRows(settings({ latePolicy: 'ACCEPT_WITH_PENALTY', latePenaltyPercent: 20 }), 0, t),
    ).toContainEqual({
      label: `${rules}.late`,
      value: `${rules}.latePenalty {"percent":20}`,
    });
  });
});

describe('linked-challenge review copy', () => {
  for (const gradingMode of ['AUTOMATIC', 'MANUAL', 'MIXED'] as const) {
    it('translates ' + gradingMode + ' instead of exposing its enum', () => {
      const rows = reviewInheritedRuleRows(settings({ gradingMode }), '60', t);
      expect(rows[2].value).toBe('challengeSettings.options.gradingMode.' + gradingMode);
    });
  }
  for (const scoreRounding of ['HALF_UP', 'DOWN', 'NONE'] as const) {
    it('translates rounding ' + scoreRounding, () => {
      expect(reviewInheritedRuleRows(settings({ scoreRounding }), '60', t)[1].value).toBe(
        'challengeSettings.options.scoreRounding.' + scoreRounding,
      );
    });
  }
  for (const thresholdInclusive of [true, false]) {
    it('explains equality at the configured threshold: ' + thresholdInclusive, () => {
      expect(reviewInheritedRuleRows(settings({ thresholdInclusive }), '60', t)[0].value).toBe(
        'challengeCreate.rules.' +
          (thresholdInclusive ? 'thresholdAtLeast' : 'thresholdOver') +
          ' {"value":"60"}',
      );
    });
  }
  for (const onTimeLimit of ['SUBMIT', 'CLOSE', 'MARK_LATE'] as const) {
    it('translates time-limit action ' + onTimeLimit, () => {
      expect(reviewInheritedRuleRows(settings({ onTimeLimit }), '60', t)[3].value).toBe(
        'challengeSettings.options.onTimeLimit.' + onTimeLimit,
      );
    });
  }
  it('keeps zero rewards and distinguishes an absent timeout', () => {
    const rows = reviewInheritedRuleRows(settings({ coins: 0, onTimeLimit: null }), '60', t);
    expect(rows[3].value).toBe('challengeNodeCreate.review.none');
    expect(rows[5].value).toBe(0);
  });
  it('uses the singular when drawing the only available question', () => {
    expect(
      reviewContentStatus(t, { state: 'configured', count: 1, draw: 1, total: '100' }).detail,
    ).toBe(
      'challengeNodeCreate.review.content.configured.detailDrawOne {"draw":1,"count":1,"total":"100"}',
    );
  });
});

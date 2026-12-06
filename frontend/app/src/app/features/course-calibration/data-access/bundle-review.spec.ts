import { describe, expect, it } from 'vitest';

import { doubtfulDimensions, isDoubtful, ReviewCase, scoreSourceKey } from './bundle-review';

const CASE: ReviewCase = {
  id: 'a1',
  order: 0,
  transcript: [],
  reference_scores: { claridad: 80, autonomia: 60 },
};

describe('scoreSourceKey', () => {
  it('names where a reference score comes from; a missing source is the teacher', () => {
    expect(scoreSourceKey('TARGET')).toBe('calibrationFlow.review.source.TARGET');
    expect(scoreSourceKey('MODEL_ACCEPTED')).toBe('calibrationFlow.review.source.MODEL_ACCEPTED');
    expect(scoreSourceKey('TEACHER')).toBe('calibrationFlow.review.source.TEACHER');
    expect(scoreSourceKey(undefined)).toBe('calibrationFlow.review.source.TEACHER');
  });
});

describe('what is doubtful in a case', () => {
  it('uses team differences instead of the legacy score gap when available', () => {
    const agreed = {
      ...CASE,
      rehearsal_scores: { claridad: 1 },
      rehearsal_team: {
        has_differences: false,
        dimensions: [{ key: 'claridad', outcome: 'AGREED' as const, final: 1 }],
      },
    };
    expect(isDoubtful(agreed, keys)).toBe(false);
    const disputed = {
      ...agreed,
      rehearsal_team: {
        has_differences: true,
        dimensions: [{ key: 'claridad', outcome: 'DOUBT' as const }],
      },
    };
    expect(doubtfulDimensions(disputed, keys)).toEqual(['claridad']);
  });
  const keys = ['claridad', 'autonomia'];

  it('flags a dimension whose rehearsal is 15 points or more from the reference', () => {
    const item = { ...CASE, rehearsal_scores: { claridad: 64, autonomia: 55 } };
    expect(doubtfulDimensions(item, keys)).toEqual(['claridad']);
    expect(isDoubtful(item, keys)).toBe(true);
  });

  it('is not doubtful when the rehearsal is close, or when there is none', () => {
    expect(isDoubtful({ ...CASE, rehearsal_scores: { claridad: 70, autonomia: 60 } }, keys)).toBe(
      false,
    );
    expect(isDoubtful(CASE, keys)).toBe(false);
  });

  it('is doubtful when the case is unstable, whatever the scores say', () => {
    expect(isDoubtful({ ...CASE, unstable: true }, keys)).toBe(true);
  });
});

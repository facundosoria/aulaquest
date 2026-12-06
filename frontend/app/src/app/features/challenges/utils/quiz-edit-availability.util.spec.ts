import { describe, expect, it } from 'vitest';

import { offersQuizEdit, quizEditAvailability } from './quiz-edit-availability.util';

describe('quizEditAvailability', () => {
  it('lets a draft be edited', () => {
    expect(quizEditAvailability({ status: 'DRAFT' })).toBe('available');
  });

  it('lets a published challenge be edited: its attempts keep their version', () => {
    expect(quizEditAvailability({ status: 'PUBLISHED' })).toBe('available');
  });

  it('closes an archived challenge', () => {
    expect(quizEditAvailability({ status: 'ARCHIVED' })).toBe('archived');
  });
});

describe('offersQuizEdit', () => {
  it('offers the action only for theoretical challenges the viewer manages', () => {
    expect(offersQuizEdit({ type: 'THEORETICAL' }, true)).toBe(true);
    expect(offersQuizEdit({ type: 'THEORETICAL' }, false)).toBe(false);
  });

  it('never offers it for a practical challenge, which has no quiz', () => {
    expect(offersQuizEdit({ type: 'PRACTICAL' }, true)).toBe(false);
  });
});

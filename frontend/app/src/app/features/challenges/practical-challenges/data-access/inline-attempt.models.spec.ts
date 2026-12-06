import { describe, expect, it } from 'vitest';

import {
  EMPTY_ANSWER,
  addRange,
  isInlineType,
  linesOf,
  rangeLabel,
  toInlineAnswer,
  toInlineAnswerWire,
  toInlineAttemptView,
  toInlineResult,
  toInlineReview,
} from './inline-attempt.models';
import { ChallengeType } from './practical-challenges.models';

describe('inline attempt models', () => {
  it('maps the snake_case view without touching the blank ids', () => {
    const view = toInlineAttemptView({
      attempt_id: 'a-1',
      challenge_id: 'c-1',
      challenge_type: ChallengeType.CodeCompletion,
      title: 'Max',
      statement: 'Find the max',
      source: 'if ([[1]]) {}',
      line_count: 1,
      blanks: [{ blank_id: 'max_cond', number: 1, options: ['a', 'b'] }],
      answer: { blanks: { max_cond: 'a' } },
      revision: 3,
      status: 'IN_PROGRESS',
    });

    expect(view.blanks).toEqual([
      { blankId: 'max_cond', number: 1, kind: 'OPTIONS', options: ['a', 'b'] },
    ]);
    expect(view.answer).toEqual({ bugRanges: [], blanks: { max_cond: 'a' } });
    expect(view.savedAt).toBeNull();
    expect(view.deadline).toBeNull();
    expect(view.submittedAt).toBeNull();
  });

  it('tells a blank the student writes from one with options', () => {
    const view = toInlineAttemptView({
      attempt_id: 'a-1',
      challenge_id: 'c-1',
      challenge_type: ChallengeType.CodeCompletion,
      title: 'Max',
      statement: '',
      source: '[[1]]',
      line_count: 1,
      blanks: [{ blank_id: 'cond', number: 1, kind: 'FREE_TEXT', options: [] }],
      revision: 0,
      status: 'IN_PROGRESS',
    });

    expect(view.blanks[0].kind).toBe('FREE_TEXT');
  });

  it('maps the answer both ways and the result', () => {
    const answer = { bugRanges: [{ from: 5, to: 7 }], blanks: { x: 'y' } };

    expect(toInlineAnswer(toInlineAnswerWire(answer))).toEqual(answer);
    expect(toInlineAnswer(null)).toEqual(EMPTY_ANSWER);
    expect(
      toInlineResult({
        attempt_id: 'a-1',
        status: 'GRADED',
        quality: 100,
        submitted_at: '2026-10-14T12:00:00Z',
        items: [{ item_id: 'bugs', correct: true }],
      }),
    ).toEqual({
      attemptId: 'a-1',
      status: 'GRADED',
      quality: 100,
      submittedAt: '2026-10-14T12:00:00Z',
      items: [{ itemId: 'bugs', correct: true }],
    });
    expect(toInlineResult({ attempt_id: 'a-1', status: 'IN_PROGRESS' }).items).toEqual([]);
  });

  it('tells the inline types', () => {
    expect(isInlineType(ChallengeType.BugHunting)).toBe(true);
    expect(isInlineType(ChallengeType.CodeCompletion)).toBe(true);
    expect(isInlineType(ChallengeType.AlgorithmsWithAutomaticTests)).toBe(false);
    expect(isInlineType(undefined)).toBe(false);
  });

  it('splits the lines of the code ignoring a trailing break', () => {
    expect(linesOf('a\nb\n')).toEqual(['a', 'b']);
    expect(linesOf('a\r\nb')).toEqual(['a', 'b']);
    expect(linesOf('')).toEqual(['']);
  });

  it('adds a range replacing the ranges it overlaps and keeps them sorted', () => {
    const ranges = [
      { from: 2, to: 3 },
      { from: 8, to: 9 },
    ];

    expect(addRange(ranges, { from: 5, to: 5 })).toEqual([
      { from: 2, to: 3 },
      { from: 5, to: 5 },
      { from: 8, to: 9 },
    ]);
    expect(addRange(ranges, { from: 3, to: 8 })).toEqual([{ from: 3, to: 8 }]);
    expect(addRange(ranges, { from: 4, to: 7 })).toHaveLength(3);
  });

  it('labels a range', () => {
    expect(rangeLabel({ from: 4, to: 4 })).toBe('4');
    expect(rangeLabel({ from: 4, to: 6 })).toBe('4–6');
  });

  it('maps the teacher review, dropping empty descriptions and blank answers', () => {
    const review = toInlineReview({
      attempt_id: 'a-1',
      challenge_type: ChallengeType.CodeCompletion,
      scoring_mode: 'PROPORTIONAL',
      source: 'x = [[1]];',
      marked_ranges: [{ from: 2, to: 3, correct: true }],
      bugs: [{ id: 'b1', lines: { from: 2, to: 3 }, description: '  ' }],
      blanks: [
        {
          blank_id: 'my_Blank',
          number: 1,
          kind: 'FREE_TEXT',
          answer: ' ',
          correct: false,
          expected: 'y',
        },
      ],
    });

    expect(review.scoringMode).toBe('PROPORTIONAL');
    expect(
      toInlineReview({ attempt_id: 'a-2', challenge_type: ChallengeType.BugHunting, source: '' })
        .scoringMode,
    ).toBe('ALL_OR_NOTHING');
    expect(review.markedRanges).toEqual([{ from: 2, to: 3, correct: true }]);
    expect(review.bugs).toEqual([{ id: 'b1', lines: { from: 2, to: 3 }, description: null }]);
    expect(review.blanks).toEqual([
      {
        blankId: 'my_Blank',
        number: 1,
        kind: 'FREE_TEXT',
        answer: null,
        correct: false,
        expected: 'y',
        accepted: [],
      },
    ]);
  });
});

import { describe, expect, it } from 'vitest';

import { isQuestionAnswered, unansweredCount } from './answer-completeness';
import { StudentQuestion } from './student-attempt.models';

const question = (
  itemVersionId: number,
  type = 'TRUE_FALSE',
  payload: unknown = {},
): StudentQuestion => ({ itemVersionId, statement: 'Q', type, points: 0, payload });

const cloze = question(3, 'CLOZE', {
  text: 'a ___ b ___',
  blanks: [{ type: 'SHORT_ANSWER' }, { type: 'SHORT_ANSWER' }],
});

describe('answer completeness (HU74)', () => {
  it('counts any response as an answer, except for a cloze', () => {
    expect(isQuestionAnswered(question(1), { value: false })).toBe(true);
    expect(isQuestionAnswered(question(1), undefined)).toBe(false);
    expect(isQuestionAnswered(question(1), null)).toBe(false);
  });

  it('keeps a cloze pending until every blank has an answer', () => {
    const first = { blanks: [{ index: 0, response: { answer: 'x' } }] };
    const both = {
      blanks: [
        { index: 0, response: { answer: 'x' } },
        { index: 1, response: { answer: 'y' } },
      ],
    };

    expect(isQuestionAnswered(cloze, first)).toBe(false);
    expect(isQuestionAnswered(cloze, both)).toBe(true);
  });

  it('counts the questions left without a whole answer', () => {
    const questions = [question(1), question(2), cloze];

    expect(unansweredCount(questions, {})).toBe(3);
    expect(unansweredCount(questions, { 1: { value: true } })).toBe(2);
    expect(
      unansweredCount(questions, {
        1: { value: true },
        2: { value: false },
        3: { blanks: [{ index: 0, response: { answer: 'x' } }] },
      }),
    ).toBe(1);
    expect(
      unansweredCount(questions, {
        1: { value: true },
        2: { value: false },
        3: {
          blanks: [
            { index: 0, response: { answer: 'x' } },
            { index: 1, response: { answer: 'y' } },
          ],
        },
      }),
    ).toBe(0);
  });
});

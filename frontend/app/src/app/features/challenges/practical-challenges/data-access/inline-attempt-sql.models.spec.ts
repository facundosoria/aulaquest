import { describe, expect, it } from 'vitest';

import { toInlineAnswer, toInlineAnswerWire, toInlineResult } from './inline-attempt.models';

describe('inline attempt models, SQL field', () => {
  it('sends the answer of an SQL attempt as its script alone', () => {
    expect(toInlineAnswerWire({ bugRanges: [], blanks: {}, sql: 'SELECT 1' })).toEqual({
      sql: 'SELECT 1',
    });
    // An empty script is still a script: the server stores it.
    expect(toInlineAnswerWire({ bugRanges: [], blanks: {}, sql: '' })).toEqual({ sql: '' });
  });

  it('keeps the wire answer of the other types as it was', () => {
    expect(toInlineAnswerWire({ bugRanges: [{ from: 1, to: 2 }], blanks: { a: 'x' } })).toEqual({
      bug_ranges: [{ from: 1, to: 2 }],
      blanks: { a: 'x' },
    });
  });

  it('reads the script of the answer only when there is one', () => {
    expect(toInlineAnswer({ sql: 'SELECT 1' }).sql).toBe('SELECT 1');
    expect(toInlineAnswer({ blanks: {} })).toEqual({ bugRanges: [], blanks: {} });
  });

  it('maps the feedback of each dataset of the result', () => {
    const result = toInlineResult({
      attempt_id: 'a-1',
      status: 'GRADED',
      quality: 50,
      items: [
        { item_id: 'visible', correct: true, feedback: { verdict: 'MATCH' } },
        { item_id: 'bugs', correct: false },
      ],
    });

    expect(result.items[0].feedback?.verdict).toBe('MATCH');
    expect(result.items[1]).toEqual({ itemId: 'bugs', correct: false });
  });
});

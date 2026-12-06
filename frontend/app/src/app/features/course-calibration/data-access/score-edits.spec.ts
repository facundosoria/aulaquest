import { expect } from 'vitest';

import {
  acceptedChanges,
  acceptedScores,
  changedRows,
  draftDiffers,
  initialDraft,
  isBlockedScoreKey,
  rowError,
  rowErrors,
  ScoreEditRow,
  toCorrections,
} from './score-edits';

const ROWS: ScoreEditRow[] = [
  {
    key: 'c1|CORRECTNESS',
    caseId: 'c1',
    caseLabel: 'Caso 1',
    dimension: 'CORRECTNESS',
    criterion: 'Corrección',
    evaluator: 62,
    original: 80,
  },
  {
    key: 'c1|READABILITY',
    caseId: 'c1',
    caseLabel: 'Caso 1',
    dimension: 'READABILITY',
    criterion: 'Legibilidad',
    evaluator: 71,
    original: 70,
  },
  {
    key: 'c2|CORRECTNESS',
    caseId: 'c2',
    caseLabel: 'Caso 2',
    dimension: 'CORRECTNESS',
    criterion: 'Corrección',
    evaluator: 58,
    original: 40,
  },
];

const ORIGINALS = initialDraft(ROWS, {});

describe('rowError', () => {
  it('accepts the whole numbers of the scale, ends included', () => {
    for (const text of ['0', '1', '55', '100', ' 7 ']) expect(rowError(text)).toBeNull();
  });

  it('calls a negative number negative, however it looks', () => {
    for (const text of ['-5', '-0', ' -12', '-']) expect(rowError(text)).toBe('negative');
  });

  it('calls everything else invalid: empty, decimals, leading zeros, off the scale, text', () => {
    for (const text of ['', '  ', '1.5', '1,5', '007', '101', '1000', 'abc', '1e2', '+5']) {
      expect(rowError(text)).toBe('invalid');
    }
  });
});

describe('isBlockedScoreKey', () => {
  it('blocks the keys that write a sign, an exponent or a decimal', () => {
    for (const key of ['-', '+', 'e', 'E', '.', ',']) expect(isBlockedScoreKey(key)).toBe(true);
  });

  it('lets digits and the editing keys through', () => {
    for (const key of ['0', '9', 'Backspace', 'Tab', 'ArrowLeft', 'Enter']) {
      expect(isBlockedScoreKey(key)).toBe(false);
    }
  });
});

describe('changedRows', () => {
  it('counts nothing while every score is the original', () => {
    expect(changedRows(ROWS, ORIGINALS)).toEqual([]);
  });

  it('counts a valid score that differs from the original', () => {
    const changed = changedRows(ROWS, { ...ORIGINALS, 'c1|CORRECTNESS': '62' });
    expect(changed.map(row => row.key)).toEqual(['c1|CORRECTNESS']);
  });

  it('stops counting a row that went back to its original value', () => {
    const edited = { ...ORIGINALS, 'c1|CORRECTNESS': '62' };
    const restored = { ...edited, 'c1|CORRECTNESS': '80' };
    expect(changedRows(ROWS, edited)).toHaveLength(1);
    expect(changedRows(ROWS, restored)).toHaveLength(0);
  });

  it('does not count an invalid score as a change', () => {
    expect(changedRows(ROWS, { ...ORIGINALS, 'c1|CORRECTNESS': '-5' })).toEqual([]);
    expect(changedRows(ROWS, { ...ORIGINALS, 'c1|CORRECTNESS': '' })).toEqual([]);
    expect(changedRows(ROWS, { ...ORIGINALS, 'c1|CORRECTNESS': '101' })).toEqual([]);
  });
});

describe('rowErrors', () => {
  it('lists the rows that cannot be used, each with its error', () => {
    const errors = rowErrors(ROWS, {
      ...ORIGINALS,
      'c1|CORRECTNESS': '-5',
      'c2|CORRECTNESS': '2.5',
    });
    expect(errors.get('c1|CORRECTNESS')).toBe('negative');
    expect(errors.get('c2|CORRECTNESS')).toBe('invalid');
    expect(errors.has('c1|READABILITY')).toBe(false);
  });

  it('treats a row with no typed text as invalid', () => {
    expect(rowErrors(ROWS, {}).size).toBe(ROWS.length);
  });
});

describe('draftDiffers', () => {
  it('is false for the same scores, ignoring spaces', () => {
    expect(draftDiffers(ORIGINALS, { ...ORIGINALS, 'c1|CORRECTNESS': ' 80 ' })).toBe(false);
  });

  it('is true when any row changes, and false again when it comes back', () => {
    const edited = { ...ORIGINALS, 'c2|CORRECTNESS': '41' };
    expect(draftDiffers(ORIGINALS, edited)).toBe(true);
    expect(draftDiffers(ORIGINALS, { ...edited, 'c2|CORRECTNESS': '40' })).toBe(false);
  });

  it('compares against what was open, not against the originals', () => {
    const opened = { ...ORIGINALS, 'c1|CORRECTNESS': '62' };
    expect(draftDiffers(opened, opened)).toBe(false);
    expect(draftDiffers(opened, ORIGINALS)).toBe(true);
  });
});

describe('initialDraft', () => {
  it('opens on the teacher scores when nothing was accepted', () => {
    expect(ORIGINALS).toEqual({
      'c1|CORRECTNESS': '80',
      'c1|READABILITY': '70',
      'c2|CORRECTNESS': '40',
    });
  });

  it('opens on the last accepted score of each row', () => {
    expect(initialDraft(ROWS, { 'c1|CORRECTNESS': 62 })['c1|CORRECTNESS']).toBe('62');
    expect(initialDraft(ROWS, { 'c1|CORRECTNESS': 62 })['c1|READABILITY']).toBe('70');
  });
});

describe('acceptedScores and acceptedChanges', () => {
  it('turns the valid scores into numbers and leaves out the invalid ones', () => {
    const scores = acceptedScores(ROWS, {
      ...ORIGINALS,
      'c1|CORRECTNESS': '62',
      'c2|CORRECTNESS': 'x',
    });
    expect(scores).toEqual({ 'c1|CORRECTNESS': 62, 'c1|READABILITY': 70 });
  });

  it('counts only the accepted scores that differ from the original', () => {
    expect(acceptedChanges(ROWS, {})).toBe(0);
    expect(acceptedChanges(ROWS, acceptedScores(ROWS, ORIGINALS))).toBe(0);
    expect(acceptedChanges(ROWS, { 'c1|CORRECTNESS': 62, 'c1|READABILITY': 70 })).toBe(1);
  });
});

describe('toCorrections', () => {
  const reasonOf = ({ from, to }: { from: number; to: number }): string => `de ${from} a ${to}`;

  it('makes one correction per changed score, with the automatic reason', () => {
    const corrections = toCorrections(
      ROWS,
      { 'c1|CORRECTNESS': 62, 'c1|READABILITY': 70, 'c2|CORRECTNESS': 58 },
      reasonOf,
    );
    expect(corrections).toEqual([
      { case_id: 'c1', dimension: 'CORRECTNESS', from: 80, to: 62, reason: 'de 80 a 62' },
      { case_id: 'c2', dimension: 'CORRECTNESS', from: 40, to: 58, reason: 'de 40 a 58' },
    ]);
  });

  it('makes none when every accepted score is the original', () => {
    expect(toCorrections(ROWS, acceptedScores(ROWS, ORIGINALS), reasonOf)).toEqual([]);
  });

  it('keeps the key of a modular rubric criterion as the dimension', () => {
    const modular: ScoreEditRow = { ...ROWS[0], key: 'c1|sub-1', dimension: 'sub-1' };
    expect(toCorrections([modular], { 'c1|sub-1': 10 }, reasonOf)[0].dimension).toBe('sub-1');
  });
});

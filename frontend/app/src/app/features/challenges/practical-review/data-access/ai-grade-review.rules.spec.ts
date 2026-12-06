import { describe, expect, it } from 'vitest';

import {
  canSendCorrection,
  correctedTotal,
  correctionRows,
  hasChanges,
  readScore,
  reasonProblem,
} from './ai-grade-review.rules';

const dimensions = [
  { key: 'clarity', label: 'Claridad', weight: 60, score: 50 },
  { key: 'autonomy', label: 'Autonomía', weight: 40, score: 80 },
];

describe('AI grade review rules', () => {
  it('reads a whole score from 0 to 100 and says what is wrong with the rest', () => {
    expect(readScore(' 75 ')).toEqual({ value: 75 });
    expect(readScore('0')).toEqual({ value: 0 });
    expect(readScore('100')).toEqual({ value: 100 });
    expect(readScore('')).toEqual({ problem: 'required' });
    expect(readScore('7,5')).toEqual({ problem: 'integer' });
    expect(readScore('abc')).toEqual({ problem: 'integer' });
    expect(readScore('101')).toEqual({ problem: 'range' });
    expect(readScore('-1')).toEqual({ problem: 'range' });
  });

  it('keeps the AI score of a dimension that was not typed and recalculates the difference as it is typed', () => {
    const untouched = correctionRows(dimensions, {});
    expect(untouched.map(row => [row.typed, row.delta, row.large])).toEqual([
      ['50', 0, false],
      ['80', 0, false],
    ]);
    expect(hasChanges(untouched)).toBe(false);

    const rows = correctionRows(dimensions, { clarity: '75', autonomy: '79' });
    expect(rows.map(row => row.delta)).toEqual([25, -1]);
    expect(rows.map(row => row.large)).toEqual([true, false]);
    expect(hasChanges(rows)).toBe(true);
  });

  it('flags a change of exactly 20 points as small and one over it as large', () => {
    expect(correctionRows(dimensions, { clarity: '70' })[0].large).toBe(false);
    expect(correctionRows(dimensions, { clarity: '30' })[0].large).toBe(false);
    expect(correctionRows(dimensions, { clarity: '71' })[0].large).toBe(true);
    expect(correctionRows(dimensions, { clarity: '29' })[0].large).toBe(true);
  });

  it('has no delta while the typed score is not valid', () => {
    const [row] = correctionRows(dimensions, { clarity: 'x' });
    expect(row.value).toBeNull();
    expect(row.delta).toBeNull();
    expect(row.problem).toBe('integer');
    expect(row.large).toBe(false);
  });

  it('weights the total by the dimensions and rounds it', () => {
    expect(correctedTotal(correctionRows(dimensions, {}))).toBe(62);
    expect(correctedTotal(correctionRows(dimensions, { clarity: '75', autonomy: '79' }))).toBe(77);
    expect(correctedTotal(correctionRows(dimensions, { clarity: '' }))).toBeNull();
    expect(correctedTotal([])).toBeNull();
    expect(
      correctedTotal(correctionRows([{ key: 'k', label: 'K', weight: 0, score: 10 }], {})),
    ).toBeNull();
  });

  it('asks for a reason of at most 2000 characters', () => {
    expect(reasonProblem('   ')).toBe('required');
    expect(reasonProblem('x'.repeat(2001))).toBe('tooLong');
    expect(reasonProblem('x'.repeat(2000))).toBeNull();
  });

  it('can be sent only with valid scores, a change, every big change confirmed and a reason', () => {
    const rows = correctionRows(dimensions, { clarity: '75' });
    expect(canSendCorrection(rows, new Set(), 'porque sí')).toBe(false);
    expect(canSendCorrection(rows, new Set(['clarity']), '')).toBe(false);
    expect(canSendCorrection(rows, new Set(['clarity']), 'porque sí')).toBe(true);
    expect(canSendCorrection(correctionRows(dimensions, {}), new Set(), 'sin cambios')).toBe(false);
    expect(
      canSendCorrection(correctionRows(dimensions, { clarity: 'x' }), new Set(), 'motivo'),
    ).toBe(false);
    const small = correctionRows(dimensions, { clarity: '55' });
    expect(canSendCorrection(small, new Set(), 'cambio chico')).toBe(true);
  });
});

import { adjustToWholeTotal, weightError, weightTotal } from './rubric-weights';

describe('rubric weights', () => {
  it('accepts only whole numbers from 1 to 100', () => {
    expect(weightError(1)).toBeNull();
    expect(weightError(50)).toBeNull();
    expect(weightError(100)).toBeNull();
  });

  it('says why a weight is rejected', () => {
    expect(weightError(null)).toBe('required');
    expect(weightError(undefined)).toBe('required');
    expect(weightError(Number.NaN)).toBe('required');
    expect(weightError(50.5)).toBe('notInteger');
    expect(weightError(0)).toBe('outOfRange');
    expect(weightError(-5)).toBe('outOfRange');
    expect(weightError(101)).toBe('outOfRange');
  });

  it('is valid only when every weight is valid and they add up to exactly 100', () => {
    const rubric = (weights: (number | null)[]): { weight: number | null }[] =>
      weights.map(weight => ({ weight }));

    expect(weightTotal(rubric([40, 30, 30]))).toEqual({ total: 100, missing: 0, valid: true });
    expect(weightTotal(rubric([40, 30, 29]))).toEqual({ total: 99, missing: 1, valid: false });
    expect(weightTotal(rubric([40, 30, 31]))).toEqual({ total: 101, missing: -1, valid: false });
    expect(weightTotal(rubric([100]))).toEqual({ total: 100, missing: 0, valid: true });
  });

  it('rejects a total of 100 reached with decimals, a zero or an empty weight', () => {
    const rubric = (weights: (number | null)[]): { weight: number | null }[] =>
      weights.map(weight => ({ weight }));

    expect(weightTotal(rubric([33.3, 33.3, 33.4]))).toEqual({
      total: 100,
      missing: 0,
      valid: false,
    });
    expect(weightTotal(rubric([0, 50, 50])).valid).toBe(false);
    expect(weightTotal(rubric([null, 50, 50])).valid).toBe(false);
  });

  it('never accepts a rubric without dimensions', () => {
    expect(weightTotal([])).toEqual({ total: 0, missing: 100, valid: false });
  });

  it('adjusts whole weights to 100 in proportion, each at least 1', () => {
    expect(adjustToWholeTotal([20, 20, 20, 20, 10])).toEqual([23, 22, 22, 22, 11]);
    expect(adjustToWholeTotal([1, 1, 1])).toEqual([34, 33, 33]);
    expect(adjustToWholeTotal([0, null, 50, 50, 100])).toEqual([1, 1, 25, 25, 48]);
    expect(
      weightTotal(adjustToWholeTotal([7, 13, 29, 3, 61]).map(weight => ({ weight }))).valid,
    ).toBe(true);
  });

  it('leaves the weights as they are while all of them are empty or 0', () => {
    expect(adjustToWholeTotal([0, null, 0])).toEqual([0, null, 0]);
  });
});

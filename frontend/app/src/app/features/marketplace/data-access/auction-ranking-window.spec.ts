import { describe, expect, it } from 'vitest';

import { rankingWindow } from './auction-ranking-window';

const rows = (count: number): number[] => Array.from({ length: count }, (_, index) => index + 1);

describe('rankingWindow', () => {
  it('shows the top three, a gap and the own row with three after it, for a student far down', () => {
    const window = rankingWindow(rows(11), 6);

    expect(window.top).toEqual([1, 2, 3]);
    expect(window.gap).toBe(true);
    expect(window.tail).toEqual([7, 8, 9, 10]);
  });

  it('keeps the head whole, with no gap, for a student among the first ones', () => {
    const window = rankingWindow(rows(11), 2);

    expect(window.gap).toBe(false);
    expect(window.top).toEqual(rows(6));
    expect(window.tail).toEqual([]);
  });

  it('extends the head to show the own row and the ones after it', () => {
    expect(rankingWindow(rows(11), 5).top).toEqual(rows(9));
  });

  it('shows the first six, with no gap, when the student has no row', () => {
    expect(rankingWindow(rows(4), -1)).toEqual({ top: rows(4), gap: false, tail: [] });
    expect(rankingWindow(rows(20), -1).top).toEqual(rows(6));
  });

  it('stops the tail at the end of the list', () => {
    expect(rankingWindow(rows(8), 7).tail).toEqual([8]);
  });
});

import { describe, expect, it } from 'vitest';

import { gapRevealed, gapTotal, hiddenGaps } from './hidden-gaps';

describe('hiddenGaps', () => {
  it('places a gap before, between and after the hunks, with the old-side offset', () => {
    const gaps = hiddenGaps(
      [
        { oldStart: 5, oldCount: 3, newStart: 5, newCount: 7 },
        { oldStart: 12, oldCount: 4, newStart: 16, newCount: 4 },
      ],
      'a.java',
    );

    expect(gaps.map(gap => [gap.newStart, gap.newEnd, gap.offset, gap.revealFromEnd])).toEqual([
      [1, 4, 0, true],
      [12, 15, -4, true],
      [20, null, -4, false],
    ]);
  });

  it('carries the line shift of earlier hunks into the old numbers of the next gap', () => {
    const gaps = hiddenGaps(
      [
        { oldStart: 1, oldCount: 1, newStart: 1, newCount: 3 },
        { oldStart: 10, oldCount: 1, newStart: 12, newCount: 1 },
      ],
      'a.java',
    );

    expect(gaps[1]).toMatchObject({ newStart: 4, newEnd: 11, offset: -2 });
  });

  it('gives a single trailing gap from the first line when there is no hunk', () => {
    expect(hiddenGaps([], 'a.java')).toEqual([
      {
        key: 'a.java#0',
        path: 'a.java',
        newStart: 1,
        newEnd: null,
        offset: 0,
        revealFromEnd: false,
      },
    ]);
  });

  it('keys every gap by path and position', () => {
    const keys = hiddenGaps([{ oldStart: 3, oldCount: 1, newStart: 3, newCount: 1 }], 'b.java').map(
      gap => gap.key,
    );
    expect(keys).toEqual(['b.java#0', 'b.java#1']);
  });
});

describe('gapTotal and gapRevealed', () => {
  const before = { key: 'k', path: 'p', newStart: 1, newEnd: 30, offset: 0, revealFromEnd: true };
  const after = {
    key: 'k',
    path: 'p',
    newStart: 40,
    newEnd: null,
    offset: 0,
    revealFromEnd: false,
  };

  it('counts the lines of a closed gap and leaves an open one unknown until the file is known', () => {
    expect(gapTotal(before, null)).toBe(30);
    expect(gapTotal(after, null)).toBeNull();
    expect(gapTotal(after, 55)).toBe(16);
  });

  it('reveals from the hunk upwards for gaps before a hunk, and from the hunk downwards after the last', () => {
    expect(gapRevealed(before, 20, null)).toEqual({ from: 11, to: 30 });
    expect(gapRevealed(after, 5, 55)).toEqual({ from: 40, to: 44 });
    expect(gapRevealed(after, 0, 55)).toBeNull();
  });

  it('never reveals more lines than the gap has', () => {
    expect(gapRevealed(before, 50, null)).toEqual({ from: 1, to: 30 });
    expect(gapTotal({ ...before, newStart: 5, newEnd: 4 }, null)).toBe(0);
  });
});

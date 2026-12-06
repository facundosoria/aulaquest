import type { HunkRange } from '../../data-access/unified-patch';

/** A run of lines the diff does not show: before the first hunk, between two, or after the last. */
export interface HiddenGap {
  readonly key: string;
  readonly path: string;
  /** First line of the gap, in the new file. */
  readonly newStart: number;
  /** Last line of the gap, in the new file; `null` after the last hunk until the file is known. */
  readonly newEnd: number | null;
  /** Old line = new line + offset. */
  readonly offset: number;
  /** Gaps before a hunk reveal upwards from that hunk; the trailing gap reveals downwards. */
  readonly revealFromEnd: boolean;
}

/** Start of a hunk side as the lines it occupies; a zero-length side starts after its header line. */
function firstLines(hunk: HunkRange): { oldStart: number; newStart: number } {
  return {
    oldStart: hunk.oldCount === 0 ? hunk.oldStart + 1 : hunk.oldStart,
    newStart: hunk.newCount === 0 ? hunk.newStart + 1 : hunk.newStart,
  };
}

/**
 * The gaps of a file around its hunks: one before the first hunk, one between each pair, and one
 * after the last. A file without hunks has a single trailing gap from its first line.
 * @param hunks ranges of the hunks, in order
 * @param path path of the file, used to build the gap keys
 * @returns one gap per position, `hunks.length + 1` of them
 */
export function hiddenGaps(hunks: readonly HunkRange[], path: string): HiddenGap[] {
  const [head] = hunks;
  if (!head) {
    return [{ key: `${path}#0`, path, newStart: 1, newEnd: null, offset: 0, revealFromEnd: false }];
  }
  const first = firstLines(head);
  const gaps: HiddenGap[] = [
    {
      key: `${path}#0`,
      path,
      newStart: 1,
      newEnd: first.newStart - 1,
      offset: 0,
      revealFromEnd: true,
    },
  ];
  hunks.forEach((hunk, index) => {
    const start = firstLines(hunk);
    const newAfter = start.newStart + hunk.newCount;
    const oldAfter = start.oldStart + hunk.oldCount;
    const next = hunks[index + 1];
    gaps.push({
      key: `${path}#${index + 1}`,
      path,
      newStart: newAfter,
      newEnd: next ? firstLines(next).newStart - 1 : null,
      offset: oldAfter - newAfter,
      revealFromEnd: next !== undefined,
    });
  });
  return gaps;
}

/**
 * Number of lines of a gap, or `null` while the file length is not known and the gap is open.
 * @param gap the gap
 * @param fileLength lines of the new file, when it is loaded
 */
export function gapTotal(gap: HiddenGap, fileLength: number | null): number | null {
  const end = gap.newEnd ?? fileLength;
  if (end === null) return null;
  return Math.max(0, end - gap.newStart + 1);
}

/**
 * The new-file lines a gap shows after `shown` expansions, or `null` when nothing is shown yet.
 * Gaps before a hunk show their lines next to the hunk; the trailing gap shows them after the
 * previous hunk.
 * @param gap the gap
 * @param shown lines revealed so far
 * @param fileLength lines of the new file, when it is loaded
 * @returns an inclusive range of new-file lines, or `null`
 */
export function gapRevealed(
  gap: HiddenGap,
  shown: number,
  fileLength: number | null,
): { from: number; to: number } | null {
  const total = gapTotal(gap, fileLength);
  if (!total) return null;
  const count = Math.min(shown, total);
  if (count === 0) return null;
  if (gap.revealFromEnd) {
    const end = gap.newEnd ?? gap.newStart;
    return { from: end - count + 1, to: end };
  }
  return { from: gap.newStart, to: gap.newStart + count - 1 };
}

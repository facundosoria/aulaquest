/** Rows shown from the top of a long ranking before the gap. */
const TOP_ROWS = 3;
/** Rows of the near-top list when the student is not in the first ones. */
const SHORT_LIST = 6;
/** The student's row and this many after it, under the gap. */
const TAIL_AFTER_ME = 3;

/** What of a ranking is on screen: the top, an optional gap, and the window around the student. */
export interface RankingWindow<T> {
  readonly top: readonly T[];
  /** Whether rows are left out between `top` and `tail`. */
  readonly gap: boolean;
  readonly tail: readonly T[];
}

/**
 * Shortens a long ranking the way the market prototype does. With no own row, or an own row
 * among the first ones, the head of the list is shown whole. A student further down sees the
 * top three, a gap, and their own row with the three after it.
 *
 * @param rows ranking rows in order, best first
 * @param meIndex index of the student's row in `rows`, or -1 when there is none
 */
export function rankingWindow<T>(rows: readonly T[], meIndex: number): RankingWindow<T> {
  if (meIndex < 0) return { top: rows.slice(0, SHORT_LIST), gap: false, tail: [] };
  if (meIndex < SHORT_LIST) {
    return {
      top: rows.slice(0, Math.max(SHORT_LIST, meIndex + TAIL_AFTER_ME + 1)),
      gap: false,
      tail: [],
    };
  }
  return {
    top: rows.slice(0, TOP_ROWS),
    gap: true,
    tail: rows.slice(meIndex, meIndex + TAIL_AFTER_ME + 1),
  };
}

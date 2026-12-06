/**
 * `top` of a sticky side column. It sits one rem below whatever sticks above it (`inset`), and
 * goes negative by the part of the column that does not fit, so a column taller than the view
 * follows the page until its end shows and then stays: no inner scrollbar, nothing cut off.
 */
export function columnStickyTop(args: {
  /** Height of the scrollport (the window or the shell's main area). */
  view: number;
  columnHeight: number;
  rem: number;
  /** Space taken by sticky bars above the columns (the course tabs under the shell header). */
  inset: number;
}): number {
  const { view, columnHeight, rem, inset } = args;
  return Math.min(inset + rem, view - columnHeight - rem);
}

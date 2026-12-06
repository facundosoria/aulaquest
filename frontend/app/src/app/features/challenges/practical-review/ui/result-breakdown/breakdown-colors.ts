/**
 * Colour of each evaluation, shared by its segment in the summary bar and its dot in the table, so
 * the reader matches one to the other. The theme has four categorical colours, so the accents
 * complete the set. TODO(ui-kit#269): use the categorical palette of GenericStackedBar.
 */
const BREAKDOWN_COLORS = [
  'var(--accent-primary-fill)',
  'var(--category-1)',
  'var(--accent-secondary-fill)',
  'var(--category-2)',
  'var(--category-4)',
  'var(--category-3)',
  'var(--accent-gold-fill)',
] as const;

/** Colour of the evaluation at `index`; the set repeats past its seventh evaluation. */
export function breakdownColor(index: number): string {
  return BREAKDOWN_COLORS[index % BREAKDOWN_COLORS.length];
}

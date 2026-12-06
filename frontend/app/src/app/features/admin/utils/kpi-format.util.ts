/** Shown instead of a value the backend hides (insufficient sample, or before the course closes). */
export const HIDDEN_VALUE = '–';

/**
 * Formats a percentage of the KPI dashboard.
 *
 * @param value the percentage, or null/undefined when the backend hides it.
 * @returns the percentage with one decimal, or a dash.
 */
export function formatPercent(value: number | null | undefined): string {
  return value == null ? HIDDEN_VALUE : `${value.toFixed(1)} %`;
}

/**
 * Formats a count of the KPI dashboard.
 *
 * @param value the count, or null/undefined while it is hidden.
 * @returns the count, or a dash.
 */
export function formatCount(value: number | null | undefined): string {
  return value == null ? HIDDEN_VALUE : value.toString();
}
/**
 * Formats a Net Promoter Score of the KPI dashboard.
 *
 * @param value the NPS score, or null/undefined when the backend hides it.
 * @returns the score with one decimal, or a dash.
 */
export function formatNps(value: number | null | undefined): string {
  return value == null ? HIDDEN_VALUE : value.toFixed(1);
}

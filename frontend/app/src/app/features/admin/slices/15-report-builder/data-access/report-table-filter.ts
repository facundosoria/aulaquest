/**
 * Search and column filters of the results table, as the user types them. The Backoffice applies
 * them to every row of the report (see `ReportResultsQuery`); these helpers read what was typed.
 * All functions are pure and unit-tested in `report-table-filter.spec.ts`.
 */

/** What the user typed or chose to narrow the rows. */
export interface ReportTableFilters {
  readonly query: string;
  /** Chosen text by dimension; a missing key or an empty text means every value. */
  readonly dimensions: Readonly<Record<string, string>>;
  /** Bounds typed by metric, as text; a bound that is not a number is ignored. */
  readonly ranges: Readonly<Record<string, ReportRangeFilter>>;
}

/** Lower and upper bound of a metric column, as typed. */
export interface ReportRangeFilter {
  readonly min: string;
  readonly max: string;
}

/** No search and no filter. */
export const NO_FILTERS: ReportTableFilters = { query: '', dimensions: {}, ranges: {} };

/**
 * Lowercase, accent-free form of a text, so a search for "programacion" finds "Programación".
 *
 * @param text any text
 */
export function normalizeText(text: string): string {
  return text
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
    .trim();
}

/**
 * Reads a bound typed in a range filter. A comma is accepted as the decimal mark.
 *
 * @param text what the user typed
 * @returns the number, or null when there is none or it is not one
 */
export function parseBound(text: string): number | null {
  const trimmed = text.trim().replace(',', '.');
  if (trimmed === '') {
    return null;
  }
  const value = Number(trimmed);
  return Number.isFinite(value) ? value : null;
}

/** True when the range has at least one bound that is a number. */
function isActiveRange(range: ReportRangeFilter): boolean {
  return parseBound(range.min) !== null || parseBound(range.max) !== null;
}

/**
 * Number of filters in force, for "Clear filters (n)": the search counts as one, and so does each
 * dimension with a chosen value and each metric with a bound.
 *
 * @param filters search and filters
 */
export function activeFilterCount(filters: ReportTableFilters): number {
  const query = normalizeText(filters.query) === '' ? 0 : 1;
  const dimensions = Object.values(filters.dimensions).filter(chosen => chosen !== '').length;
  return query + dimensions + activeRangeCount(filters);
}

/** Metrics with a bound in force; the ones that live in the "More filters" disclosure. */
export function activeRangeCount(filters: ReportTableFilters): number {
  return Object.values(filters.ranges).filter(isActiveRange).length;
}

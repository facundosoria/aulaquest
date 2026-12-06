import { ReportExportFormat, ReportExportJob, ReportExportStatus } from './report-export.models';

/**
 * Search and filters of the list of exports asked for in the session: what the user typed, the
 * state and the format chosen and the range of the day they were created. All functions are pure
 * and unit-tested in `report-export-job-filter.spec.ts`.
 */

/** What narrows the list. An empty text means no filter. */
export interface ReportExportJobFilters {
  readonly query: string;
  readonly status: ReportExportStatus | '';
  readonly format: ReportExportFormat | '';
  /** First day of the range, `yyyy-MM-dd`, as a date field gives it. */
  readonly from: string;
  /** Last day of the range, included. */
  readonly to: string;
}

/** No search and no filter. */
export const NO_JOB_FILTERS: ReportExportJobFilters = {
  query: '',
  status: '',
  format: '',
  from: '',
  to: '',
};

/**
 * Lowercase, accent-free form of a text, so a search for "metricas" finds "Métricas".
 *
 * @param text any text
 */
export function normalizeSearchText(text: string): string {
  return text
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
    .trim();
}

/**
 * The day an instant falls on in the zone of the user, as a date field writes it.
 *
 * @param instant ISO-8601 instant, or null when the server did not say
 * @returns `yyyy-MM-dd`, or null when there is no valid instant
 */
export function localDay(instant: string | null): string | null {
  if (instant === null) {
    return null;
  }
  const date = new Date(instant);
  if (Number.isNaN(date.getTime())) {
    return null;
  }
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

/**
 * Tells whether an export passes the search and every filter. An export with no creation time does
 * not pass a date bound.
 *
 * @param job the export
 * @param searchText what the list says about it (report, course, format, state), normalized
 * @param filters search and filters in force
 */
export function jobMatches(
  job: ReportExportJob,
  searchText: string,
  filters: ReportExportJobFilters,
): boolean {
  const query = normalizeSearchText(filters.query);
  if (query !== '' && !searchText.includes(query)) {
    return false;
  }
  if (filters.status !== '' && job.status !== filters.status) {
    return false;
  }
  if (filters.format !== '' && job.format !== filters.format) {
    return false;
  }
  if (filters.from !== '' || filters.to !== '') {
    const day = localDay(job.createdAt);
    if (day === null || (filters.from !== '' && day < filters.from)) {
      return false;
    }
    if (filters.to !== '' && day > filters.to) {
      return false;
    }
  }
  return true;
}

/** Bounds of the range of dates in force (0, 1 or 2): the ones in the disclosure of the bar. */
export function activeDateBounds(filters: ReportExportJobFilters): number {
  return (filters.from !== '' ? 1 : 0) + (filters.to !== '' ? 1 : 0);
}

/**
 * Number of filters in force, for "Clear filters (n)": the search, the state, the format and each
 * bound of the range of dates.
 *
 * @param filters search and filters
 */
export function activeJobFilterCount(filters: ReportExportJobFilters): number {
  return (
    (normalizeSearchText(filters.query) === '' ? 0 : 1) +
    (filters.status === '' ? 0 : 1) +
    (filters.format === '' ? 0 : 1) +
    activeDateBounds(filters)
  );
}

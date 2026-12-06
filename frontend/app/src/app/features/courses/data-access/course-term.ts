/** Academic period of a course, read from its dates: the backend has no cuatrimestre field. */
export type CourseTerm =
  | { readonly kind: 'term'; readonly year: number; readonly term: 1 | 2 }
  | { readonly kind: 'range'; readonly start: string; readonly end: string };

/** What the period text needs from the translation port. */
export interface CourseTermText {
  t(key: string, params?: Record<string, unknown>): string;
  locale(): string;
}

/** Year and month (1-12) of an ISO date, read from the text so the time zone cannot move them. */
function yearMonth(value: string): { year: number; month: number } | null {
  const match = /^(\d{4})-(\d{2})/.exec(value);
  return match ? { year: Number(match[1]), month: Number(match[2]) } : null;
}

/**
 * Period of a course: 1.º when it starts and ends between March and July, 2.º between August and
 * December, both in the same year. Any other span keeps its exact dates.
 *
 * @param startDate ISO start date of the course
 * @param endDate ISO end date of the course
 * @returns the period, or `null` when a date cannot be read
 */
export function courseTerm(startDate: string, endDate: string): CourseTerm | null {
  const start = yearMonth(startDate);
  const end = yearMonth(endDate);
  if (!start || !end) return null;
  if (start.year === end.year) {
    if (start.month >= 3 && end.month <= 7) return { kind: 'term', year: start.year, term: 1 };
    if (start.month >= 8 && end.month <= 12) return { kind: 'term', year: start.year, term: 2 };
  }
  return { kind: 'range', start: startDate, end: endDate };
}

/**
 * Period of a course for its card: "2026 · 2.º cuatrimestre", or the months when it is not a term.
 *
 * @param startDate ISO start date of the course
 * @param endDate ISO end date of the course
 * @param i18n translation port
 * @returns the text, empty when a date cannot be read
 */
export function courseTermLabel(startDate: string, endDate: string, i18n: CourseTermText): string {
  const term = courseTerm(startDate, endDate);
  if (!term) return '';
  if (term.kind === 'term') {
    return i18n.t(`courses.term.${term.term === 1 ? 'first' : 'second'}`, { year: term.year });
  }
  const month = new Intl.DateTimeFormat(i18n.locale(), {
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  });
  // Built from the year and month of the text, so a date with no zone cannot move a month.
  const at = (value: string): string => {
    const date = yearMonth(value);
    return date ? month.format(new Date(Date.UTC(date.year, date.month - 1, 1))) : '';
  };
  return `${at(term.start)} – ${at(term.end)}`;
}

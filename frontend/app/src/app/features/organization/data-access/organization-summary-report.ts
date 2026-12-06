import { Injectable, inject } from '@angular/core';

import { Observable, forkJoin, map, of, switchMap } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import type {
  CourseCohortPageResponse,
  MyCohortSummary,
} from '../../courses/data-access/course-cohort.models';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import type { OrganizationSummaryCourse } from '../../admin/slices/07-admin-dashboard-shell/services/report-export.models';

/** Longest period the summary covers, both ends included. Matches the backend. */
export const ORGANIZATION_SUMMARY_MAX_DAYS = 366;

/** Most courses one summary request may carry. Matches the backend. */
export const ORGANIZATION_SUMMARY_MAX_COURSES = 200;

/** Cohorts asked per page of the courses list. */
const COURSES_PAGE_SIZE = 100;

/** Why a period cannot be generated, or null when it can. */
export type SummaryPeriodProblem = 'required' | 'inverted' | 'tooLong' | 'future' | null;

/** i18n key of the message for each problem with the chosen period. */
export const SUMMARY_PERIOD_PROBLEM_KEYS: Record<Exclude<SummaryPeriodProblem, null>, string> = {
  required: 'admin.settings.periodReport.errors.required',
  inverted: 'admin.settings.periodReport.errors.inverted',
  tooLong: 'admin.settings.periodReport.errors.tooLong',
  future: 'admin.settings.periodReport.errors.future',
};

/**
 * A day of the period as the closed summary shows it.
 *
 * @param value a day as YYYY-MM-DD
 * @returns the day as dd/MM/yyyy, or a dash for anything else (an empty input)
 */
export function displaySummaryDate(value: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  return match ? `${match[3]}/${match[2]}/${match[1]}` : '—';
}

/** Period of a summary: two days, YYYY-MM-DD, both included. */
export interface SummaryPeriod {
  from: string;
  to: string;
}

/**
 * Formats a day as YYYY-MM-DD in the local time zone, the format of the period on the wire.
 *
 * @param day the day
 * @returns the day as text
 */
export function isoDay(day: Date): string {
  const month = String(day.getMonth() + 1).padStart(2, '0');
  const date = String(day.getDate()).padStart(2, '0');
  return `${day.getFullYear()}-${month}-${date}`;
}

/**
 * The period a summary starts with: the last thirty days, today included.
 *
 * @param today the current day
 * @returns the period
 */
export function defaultSummaryPeriod(today: Date): SummaryPeriod {
  const from = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 29);
  return { from: isoDay(from), to: isoDay(today) };
}

/**
 * Checks a period before it is requested. Days are compared as text in YYYY-MM-DD, which orders
 * them correctly.
 *
 * @param period the period the person chose
 * @param today the current day
 * @returns the first problem found, or null
 */
export function summaryPeriodProblem(period: SummaryPeriod, today: Date): SummaryPeriodProblem {
  if (!period.from || !period.to) {
    return 'required';
  }
  if (period.from > period.to) {
    return 'inverted';
  }
  if (period.to > isoDay(today)) {
    return 'future';
  }
  const days = Math.round(
    (Date.UTC(...dateParts(period.to)) - Date.UTC(...dateParts(period.from))) / 86_400_000,
  );
  return days + 1 > ORGANIZATION_SUMMARY_MAX_DAYS ? 'tooLong' : null;
}

/** The days each calendar of the period offers, as YYYY-MM-DD; `undefined` leaves a side open. */
export interface SummaryPeriodLimits {
  fromMax: string;
  toMin: string | undefined;
  toMax: string;
}

/**
 * The days the calendars of the period offer: "Desde" up to "Hasta" and today, "Hasta" from "Desde"
 * up to today. The calendars only offer days: a typed date still reaches
 * {@link summaryPeriodProblem}, which refuses it.
 *
 * The longest period ({@link ORGANIZATION_SUMMARY_MAX_DAYS} days) does not narrow the calendars:
 * tying each one to the other by a year would keep the ADMIN from moving to a distant period in
 * one step. A period too long is refused, with its message, by {@link summaryPeriodProblem}.
 *
 * @param period the period as it stands; a missing day leaves the other side open
 * @param today the current day
 * @returns the limits of each calendar
 */
export function summaryPeriodLimits(period: SummaryPeriod, today: Date): SummaryPeriodLimits {
  const last = isoDay(today);
  return {
    fromMax: period.to && period.to < last ? period.to : last,
    toMin: period.from || undefined,
    toMax: last,
  };
}

/**
 * The courses the summary prints: those that start or end inside the period, the same rule the
 * Backoffice applies. Only these are sent, so an organization with many courses stays under the
 * limit of a request.
 *
 * @param courses every course of the session
 * @param period the period, both days included
 * @returns the courses of the period, in their order
 */
export function coursesInPeriod(
  courses: readonly OrganizationSummaryCourse[],
  period: SummaryPeriod,
): OrganizationSummaryCourse[] {
  const inPeriod = (day?: string): boolean =>
    day !== undefined && day !== '' && day >= period.from && day <= period.to;
  return courses.filter(course => inPeriod(course.startDate) || inPeriod(course.endDate));
}

/**
 * Turns a course of the courses list into the course of the summary request.
 *
 * @param cohort the cohort as the courses list returns it
 * @returns the course for the request
 */
export function summaryCourseOf(cohort: MyCohortSummary): OrganizationSummaryCourse {
  const name = cohortDisplayName({
    courseBaseName: cohort.courseBaseName ?? '',
    settings: cohort.settings,
  }).trim();
  return {
    id: cohort.id,
    name: name || cohort.courseBaseName || cohort.id,
    status: cohort.status,
    startDate: cohort.startDate,
    endDate: cohort.endDate,
  };
}

/**
 * Reads the courses the signed-in admin can list, every page of them. In an organization session
 * the list is the organization's; the Backoffice verifies it against the courses service again.
 */
@Injectable({ providedIn: 'root' })
export class OrganizationSummaryCoursesService {
  private readonly http = inject(HttpGenericService);

  /**
   * Every course of the courses list, as the summary request sends them.
   *
   * @returns the courses, one request per page after the first
   */
  readCourses(): Observable<OrganizationSummaryCourse[]> {
    return this.page(0).pipe(
      switchMap(first => {
        const rest = Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, index) =>
          this.page(index + 1),
        );
        return rest.length > 0 ? forkJoin(rest).pipe(map(pages => [first, ...pages])) : of([first]);
      }),
      map(pages => pages.flatMap(page => (page.content ?? []).map(summaryCourseOf))),
    );
  }

  private page(page: number): Observable<CourseCohortPageResponse> {
    return this.http.get<CourseCohortPageResponse>(
      `/course/course-cohorts/me?page=${page}&size=${COURSES_PAGE_SIZE}`,
      { context: skipErrorToast() },
    );
  }
}

function dateParts(day: string): [number, number, number] {
  const [year, month, date] = day.split('-').map(Number);
  return [year, month - 1, date];
}

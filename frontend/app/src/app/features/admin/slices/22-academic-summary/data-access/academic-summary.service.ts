import { HttpContext } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, forkJoin, map, of, tap } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { CourseLookupService } from '../../../data-access/course-lookup.service';
import {
  ReportDimensionFilter,
  ReportRunRequest,
  ReportRunResponse,
} from '../../../data-access/reports.models';
import {
  ACADEMIC_SUMMARY_METRICS,
  AcademicCourseRow,
  PLATFORM_OVERVIEW_ENDPOINT,
  PlatformOverview,
  REPORT_RUN_ENDPOINT,
  mapReportRowToAcademicCourse,
} from './academic-summary.models';

const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * The page of courses the summary asks for. The Backoffice filters, sorts and pages every course
 * before it answers, so the page and its total cover the whole platform.
 */
export interface AcademicSummaryQuery {
  /** Zero-based page. */
  page: number;
  size: number;
  /** Metric and direction, `KEY,asc|desc`; absent keeps the order of `order`, or the engine's. */
  sort?: string[];
  /**
   * Courses in the order to show them without a sort, never a filter: the names live in Courses,
   * so the screen sorts by name and sends the ids.
   */
  order?: ReportDimensionFilter;
  /** Courses to list: the one picked, or the ones whose name matches the search. */
  include?: ReportDimensionFilter[];
}

/**
 * Service providing platform-level and course-aggregated indicators for the
 * administrative academic summary. Periodically polls data and coordinates
 * course name resolutions.
 */
@Injectable()
export class AcademicSummaryService {
  private readonly httpService = inject(HttpGenericService);
  private readonly courseLookup = inject(CourseLookupService);

  readonly overview = signal<PlatformOverview | null>(null);
  readonly report = signal<ReportRunResponse | null>(null);
  /** The courses of the page on screen. */
  readonly courses = signal<AcademicCourseRow[]>([]);
  readonly isLoading = signal(false);
  readonly error = signal<string | null>(null);

  /** The period and the query of the rows on screen, so a failure can tell whether they still fit. */
  private shownQuery: string | null = null;

  readonly freshness = computed(() => this.report()?.freshness ?? null);
  readonly unavailableMetrics = computed(() => this.report()?.unavailableMetrics ?? []);
  /** Courses that match the query, on every page. */
  readonly totalElements = computed(() => this.report()?.totalElements ?? this.courses().length);

  /**
   * Fetches the platform-level KPIs (risk distribution and approval rate).
   */
  fetchOverview(): Observable<PlatformOverview | null> {
    return this.httpService
      .get<PlatformOverview>(PLATFORM_OVERVIEW_ENDPOINT, { context: quiet() })
      .pipe(catchError(() => of(null)));
  }

  /**
   * Runs the report engine for one page of courses, filtered and sorted there.
   *
   * @param from first day of the period
   * @param to last day of the period
   * @param query page, size, order and courses asked for
   */
  fetchReportPage(
    from: string,
    to: string,
    query: AcademicSummaryQuery,
  ): Observable<ReportRunResponse | null> {
    const body: ReportRunRequest = {
      templateId: null,
      config: {
        courseId: null,
        metrics: [...ACADEMIC_SUMMARY_METRICS],
        groupBy: ['COURSE'],
        riskLevels: [],
        from,
        to,
      },
      page: query.page,
      size: query.size,
      ...(query.sort ? { sort: query.sort } : {}),
      ...(query.order ? { order: query.order } : {}),
      ...(query.include ? { include: query.include } : {}),
    };

    return this.httpService
      .post<ReportRunResponse, ReportRunRequest>(REPORT_RUN_ENDPOINT, body, { context: quiet() })
      .pipe(catchError(() => of(null)));
  }

  /** Shows no course: the search matched none, so nothing is asked. */
  clearCourses(): void {
    this.report.set(null);
    this.courses.set([]);
    this.error.set(null);
    this.shownQuery = null;
  }

  /**
   * Refreshes both platform overview and the page of courses in parallel.
   *
   * @param from first day of the period
   * @param to last day of the period
   * @param query page, size, order and courses asked for
   */
  load(from: string, to: string, query: AcademicSummaryQuery): Observable<boolean> {
    this.isLoading.set(true);
    const asked = JSON.stringify({ from, to, query });

    return forkJoin({
      overview: this.fetchOverview(),
      report: this.fetchReportPage(from, to, query),
    }).pipe(
      tap(({ overview, report }) => {
        if (overview) {
          this.overview.set(overview);
        }
        if (report) {
          this.report.set(report);
          const rawRows = report.rows ?? [];
          const courseIds = rawRows
            .map(row => row.dimensions.COURSE)
            .filter((id): id is string => Boolean(id));

          if (courseIds.length > 0) {
            this.courseLookup.request(courseIds);
          }

          const mapped = rawRows.map(row => {
            const courseId = row.dimensions.COURSE ?? '';
            const name =
              this.courseLookup.names().get(courseId) ?? this.courseLookup.label(courseId);
            return mapReportRowToAcademicCourse(row, name);
          });
          this.courses.set(mapped);
          this.error.set(null);
          this.shownQuery = asked;
        } else if (this.shownQuery !== asked) {
          // The rows on screen answer another page, order or search: showing them would pass them
          // off as the ones asked for. Only a refresh of the same query keeps them.
          this.report.set(null);
          this.courses.set([]);
          this.shownQuery = null;
          this.error.set('LOAD_FAILED');
        }
      }),
      map(({ overview, report }) => Boolean(overview ?? report)),
      catchError(() => {
        this.error.set('LOAD_FAILED');
        return of(false);
      }),
      finalize(() => {
        this.isLoading.set(false);
      }),
    );
  }
}

import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { ReportExportFormat } from '../../07-admin-dashboard-shell/services/report-export.models';

import { CsatKpi } from './csat-kpi.models';

/** Endpoint of the platform CSAT KPIs owned by the Backoffice (ADMIN, HU13). */
export const KPI_ENDPOINT = '/backoffice/reports/platform';

/** Endpoint to download the platform KPIs: the consolidated and one row per course (ADMIN). */
export const PLATFORM_KPIS_EXPORT_ENDPOINT = '/backoffice/reports/platform/kpis/export';

/**
 * One page of the KPIs by course (ADMIN). POST because the screen may send thousands of course
 * ids; it only reads.
 */
export const COURSE_KPIS_PAGE_ENDPOINT = '/backoffice/reports/platform/courses/query';

/** Columns the Backoffice sorts the KPIs by course by; the name is sorted by the screen. */
export type CourseKpiSortColumn =
  | 'course_id'
  | 'satisfied_pct'
  | 'detractor_pct'
  | 'responses'
  | 'abstentions'
  | 'nps'
  | 'participation'
  | 'status';

/** What a page of the KPIs by course asks for. */
export interface CourseKpiPageQuery {
  /**
   * Courses to list, in the order to show them when no sort is given; null lists every course.
   * The names and dates of the courses live in Courses, so the screen resolves its search here.
   */
  courseIds: readonly string[] | null;
  sort: { column: CourseKpiSortColumn; direction: 'asc' | 'desc' } | null;
  /** Zero-based page. */
  page: number;
  size: number;
}

/** One page of the KPIs by course and the total of the matching courses. */
export interface CourseKpiPage {
  items: CsatKpi[];
  total: number;
}

/** Body of the page request; the interceptor turns its keys into snake_case. */
export function courseKpiPageBody(query: CourseKpiPageQuery): Record<string, unknown> {
  return {
    ...(query.courseIds === null ? {} : { courseIds: [...query.courseIds] }),
    ...(query.sort === null ? {} : { sort: `${query.sort.column},${query.sort.direction}` }),
    page: query.page,
    size: query.size,
  };
}

/** Reads the page envelope of the Backoffice, already in camelCase. */
export function toCourseKpiPage(raw: unknown): CourseKpiPage {
  const envelope = (raw ?? {}) as { content?: unknown; totalElements?: unknown };
  const items = Array.isArray(envelope.content) ? (envelope.content as CsatKpi[]) : [];
  const total = typeof envelope.totalElements === 'number' ? envelope.totalElements : items.length;
  return { items, total };
}

/**
 * Builds the endpoint to download a course's KPIs in any format (HU22).
 *
 * @param courseId course identifier
 * @returns the relative endpoint URL
 */
export function courseKpisExportEndpoint(courseId: string): string {
  return `/backoffice/reports/courses/${encodeURIComponent(courseId)}/kpis/export`;
}

/** Extension of the saved file per format; a new format adds its entry here. */
export const KPI_EXPORT_EXTENSIONS: Readonly<Record<ReportExportFormat, string>> = {
  CSV: 'csv',
  PDF: 'pdf',
  XLSX: 'xlsx',
};

/** What a KPI download asks for: a course, or the platform when the id is null. */
export interface KpiExportRequest {
  /** Course to download; null downloads the platform. */
  courseId: string | null;
  format: ReportExportFormat;
}

/**
 * Name of a saved KPI file, e.g. `kpis-curso_20261022.pdf`. It never carries the course id,
 * which can be a UUID: the course is in the file itself, by its name.
 *
 * @param scope whether the file is of one course or of the platform
 * @param format file format
 * @param today day of the download, for the date in the name
 * @returns the file name, with the extension of the format
 */
export function kpiExportFileName(
  scope: 'course' | 'platform',
  format: ReportExportFormat,
  today: Date,
): string {
  const day = [
    today.getFullYear(),
    String(today.getMonth() + 1).padStart(2, '0'),
    String(today.getDate()).padStart(2, '0'),
  ].join('');
  const prefix = scope === 'course' ? 'kpis-curso' : 'kpis-plataforma';
  return `${prefix}_${day}.${KPI_EXPORT_EXTENSIONS[format]}`;
}

/**
 * The platform CSAT KPIs of every course (HU13 / #322), reserved to the ADMIN: the overview and
 * the teacher panel read the whole list. It reads as soon as it exists; the KPI dashboard page reads
 * only what it shows through `CsatKpiReadService`.
 */
@Injectable({ providedIn: 'root' })
export class KpiDashboardService {
  private readonly httpService = inject(HttpGenericService);
  private readonly session = inject(TokenStoreService);

  /**
   * Platform KPIs: consolidated first, then one entry per course. Both screens that read them (the
   * KPI dashboard and the overview) tell a failure themselves, so no global toast repeats it.
   *
   * The service is a root singleton that outlives a sign-out, so the request follows the session:
   * nothing is asked while nobody is signed in, and a new account or organization (a new scope
   * revision) starts over instead of showing the previous person's KPIs.
   */
  readonly platformKpis: HttpResourceRef<CsatKpi[] | undefined> = this.httpService.resource<
    CsatKpi[]
  >(() => {
    this.session.scopeRevision();
    if (!this.session.isAuthenticated()) {
      return undefined;
    }
    return { url: KPI_ENDPOINT, context: new HttpContext().set(SKIP_ERROR_TOAST, true) };
  });

  /** The KPIs of each course: the platform view without its consolidated entry. */
  readonly courseKpis = computed<CsatKpi[]>(() => {
    if (!this.platformKpis.hasValue()) {
      return [];
    }
    return (this.platformKpis.value() ?? []).filter(
      (entry): entry is CsatKpi & { courseId: string } =>
        entry.courseId !== null && entry.courseId !== 'ALL',
    );
  });

  /**
   * Consolidated CSAT KPIs of the whole platform: the first entry of the
   * platform view, whose course id "ALL" is the platform marker.
   */
  readonly kpi = computed<CsatKpi | null>(() => {
    if (!this.platformKpis.hasValue()) {
      return null;
    }
    const list = this.platformKpis.value() ?? [];
    const consolidated =
      list.find(entry => entry.courseId === null || entry.courseId === 'ALL') ?? list[0] ?? null;
    return consolidated ? { ...consolidated, courseId: null } : null;
  });
}

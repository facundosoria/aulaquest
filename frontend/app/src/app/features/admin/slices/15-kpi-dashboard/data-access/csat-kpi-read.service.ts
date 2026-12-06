import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { ReportExportFormat } from '../../07-admin-dashboard-shell/services/report-export.models';

import { CsatKpi } from './csat-kpi.models';
import {
  COURSE_KPIS_PAGE_ENDPOINT,
  CourseKpiPage,
  CourseKpiPageQuery,
  PLATFORM_KPIS_EXPORT_ENDPOINT,
  courseKpiPageBody,
  courseKpisExportEndpoint,
  toCourseKpiPage,
} from './kpi-dashboard.service';

/** Only the consolidated KPIs of the platform, without the list of every course (ADMIN). */
export const PLATFORM_CONSOLIDATED_KPIS_ENDPOINT = '/backoffice/reports/platform/kpis';

/**
 * Builds the endpoint of the KPIs of one course (ADMIN, or the PROFESSOR of the course).
 *
 * @param courseId course identifier
 * @returns the relative endpoint URL
 */
export function courseKpisEndpoint(courseId: string): string {
  return `/backoffice/reports/courses/${encodeURIComponent(courseId)}/kpis`;
}

/**
 * The reads of the KPI dashboard page, each one asked when the page needs it. Unlike
 * `KpiDashboardService`, nothing is read when the service is created: the page never downloads the
 * KPIs of every course to show the consolidated or one course. Each resource must be created in an
 * injection context, and the page words every failure itself, so no global toast repeats it.
 */
@Injectable({ providedIn: 'root' })
export class CsatKpiReadService {
  private readonly httpService = inject(HttpGenericService);
  private readonly session = inject(TokenStoreService);

  /**
   * The consolidated KPIs of the platform. A new account or organization (a new scope revision)
   * asks again, and nothing is asked while nobody is signed in.
   *
   * @returns the resource of the consolidated, whose course id is the platform marker
   */
  consolidatedResource(): HttpResourceRef<CsatKpi | undefined> {
    return this.httpService.resource<CsatKpi>(() => {
      this.session.scopeRevision();
      if (!this.session.isAuthenticated()) {
        return undefined;
      }
      return {
        url: PLATFORM_CONSOLIDATED_KPIS_ENDPOINT,
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      };
    });
  }

  /**
   * The KPIs of one course, asked again whenever the course changes.
   *
   * @param courseId the course on screen; undefined asks nothing
   * @returns the resource of the KPIs of that course
   */
  courseResource(courseId: () => string | undefined): HttpResourceRef<CsatKpi | undefined> {
    return this.httpService.resource<CsatKpi>(() => {
      this.session.scopeRevision();
      const id = courseId();
      if (id === undefined || id.trim() === '' || !this.session.isAuthenticated()) {
        return undefined;
      }
      return {
        url: courseKpisEndpoint(id.trim()),
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      };
    });
  }

  /**
   * One page of the KPIs by course, filtered and sorted by the Backoffice, so the page and its total
   * cover every course.
   *
   * @param query the query on screen; undefined asks nothing
   * @returns the resource of the page
   */
  coursePageResource(
    query: () => CourseKpiPageQuery | undefined,
  ): HttpResourceRef<CourseKpiPage | undefined> {
    return this.httpService.resource<CourseKpiPage>(
      () => {
        const current = query();
        if (!current || !this.session.isAuthenticated()) {
          return undefined;
        }
        return {
          url: COURSE_KPIS_PAGE_ENDPOINT,
          method: 'POST',
          body: courseKpiPageBody(current),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        };
      },
      { parse: toCourseKpiPage },
    );
  }

  /**
   * Downloads the KPIs of a course, or of the platform, in a format (HU22). The KPIs have no
   * period, so no date travels with the request. The page words any failure in its own toast (a
   * refused one included), so the global toast is skipped.
   *
   * @param courseId course identifier; null downloads the platform
   * @param format file format
   * @returns an Observable emitting the file as a Blob
   */
  downloadKpisExport(courseId: string | null, format: ReportExportFormat): Observable<Blob> {
    const endpoint =
      courseId === null ? PLATFORM_KPIS_EXPORT_ENDPOINT : courseKpisExportEndpoint(courseId);
    return this.httpService.getBlob(endpoint, {
      params: { format },
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }
}

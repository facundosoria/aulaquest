import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import {
  catchError,
  EMPTY,
  exhaustMap,
  merge,
  Observable,
  switchMap,
  takeWhile,
  throwError,
  timer,
} from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { I18nPort, LangCode } from '../../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { ApiError } from '../../../../../core/models/problem-details.model';

import {
  isPlatformOnly,
  isTerminalExportStatus,
  needsDefinition,
  ReportExportFormat,
  ReportExportJob,
  ReportExportRequest,
} from './report-export.models';

/** Endpoint of the asynchronous report exports (HU09). */
export const REPORT_EXPORTS_ENDPOINT = '/backoffice/reports/exports';

/** How often a running export is checked. */
export const EXPORT_POLL_INTERVAL_MS = 2_000;

/** How long a running export is followed before giving up. */
export const EXPORT_POLL_TIMEOUT_MS = 300_000;

/** Raised when the follow-up gives up on an export that is still running. */
export class ExportFollowTimeoutError extends Error {
  constructor() {
    super('The export is still running after the follow-up timeout');
    this.name = 'ExportFollowTimeoutError';
  }
}

/**
 * Whether a failed status check is worth waiting out: a network error, a server error, a request
 * timeout or a rate limit. The error is either the raw `HttpErrorResponse` or the `ApiError` the
 * auth interceptor builds from a problem+json body.
 */
function isTransientStatusError(error: unknown): boolean {
  const status =
    error instanceof HttpErrorResponse
      ? error.status
      : error instanceof ApiError
        ? error.problem.status
        : null;
  return status !== null && (status === 0 || status >= 500 || status === 408 || status === 429);
}

/**
 * Options of a report export request: the panel shows each failure in place, and the global toast
 * would repeat it.
 *
 * @returns the request options
 */
function quiet(): { context: HttpContext } {
  return { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };
}

/**
 * Data access of the asynchronous report exports (HU09, 09-T2): requests an
 * export, follows it until it ends and downloads the generated file (CSV, PDF
 * or XLSX). The endpoint speaks snake_case: the global case converter
 * translates the bodies.
 */
@Injectable({ providedIn: 'root' })
export class ReportExportService {
  protected readonly http = inject(HttpGenericService);
  protected readonly i18n = inject(I18nPort);

  /**
   * Asks the backend for an export; it answers 202 with the job PENDING.
   *
   * @param request report type, format (CSV when absent), the course when it needs one, for the
   *   parameters audit its filters and, for the dynamic metrics, the report to run (its course
   *   travels inside it, never beside it)
   * @returns the accepted job
   */
  request(request: ReportExportRequest): Observable<ReportExportJob> {
    const hasDefinition = needsDefinition(request.exportType);
    const courseId =
      isPlatformOnly(request.exportType) || hasDefinition ? undefined : request.courseId?.trim();
    const filters = request.exportType === 'PARAMETERS_AUDIT' ? request.filters : undefined;
    const config = hasDefinition ? request.config : undefined;
    return this.http.post<
      ReportExportJob,
      ReportExportRequest & { format: ReportExportFormat; language: LangCode }
    >(
      REPORT_EXPORTS_ENDPOINT,
      {
        exportType: request.exportType,
        format: request.format ?? 'CSV',
        // The texts around the table of the PDF and the Excel come out in the language of the app.
        language: this.i18n.lang(),
        ...(courseId ? { courseId } : {}),
        ...(filters ? { filters } : {}),
        ...(config ? { config } : {}),
        ...(request.organizationId ? { organizationId: request.organizationId } : {}),
        ...(request.organizationSummary
          ? { organizationSummary: request.organizationSummary }
          : {}),
      },
      quiet(),
    );
  }

  /**
   * Current state of an export job.
   *
   * @param jobId the job id
   * @returns the job
   */
  status(jobId: string): Observable<ReportExportJob> {
    return this.http.get<ReportExportJob>(this.jobUrl(jobId), quiet());
  }

  // Emits every state read and completes with the first terminal one
  // (COMPLETED, FAILED or EXPIRED). A tick never cancels a slow status request (exhaustMap). A
  // transient failure (network, 5xx, 408, 429) only skips that tick: the next one asks again, so a
  // gateway or deploy blip never ends the follow-up. Any other error ends it, and so does a job
  // still running after EXPORT_POLL_TIMEOUT_MS (ExportFollowTimeoutError).
  /**
   * Follows an export job until it ends.
   *
   * @param jobId the job id
   * @returns the job states, the last one terminal
   */
  track(jobId: string): Observable<ReportExportJob> {
    const polling = timer(0, EXPORT_POLL_INTERVAL_MS).pipe(
      exhaustMap(() =>
        this.status(jobId).pipe(
          catchError((error: unknown) =>
            isTransientStatusError(error) ? EMPTY : throwError(() => error),
          ),
        ),
      ),
    );
    const deadline = timer(EXPORT_POLL_TIMEOUT_MS).pipe(
      switchMap(() => throwError(() => new ExportFollowTimeoutError())),
    );
    return merge(polling, deadline).pipe(
      takeWhile(job => !isTerminalExportStatus(job.status), true),
    );
  }

  /**
   * Downloads the file of a completed export (CSV, PDF or XLSX).
   *
   * @param jobId the job id
   * @returns the file content
   */
  download(jobId: string): Observable<Blob> {
    return this.http.getBlob(`${this.jobUrl(jobId)}/download`, quiet());
  }

  /**
   * Where the jobs of these exports live; a subclass serves another route with the same contract.
   *
   * @returns the endpoint, without the job
   */
  protected endpoint(): string {
    return REPORT_EXPORTS_ENDPOINT;
  }

  private jobUrl(jobId: string): string {
    return `${this.endpoint()}/${encodeURIComponent(jobId)}`;
  }
}

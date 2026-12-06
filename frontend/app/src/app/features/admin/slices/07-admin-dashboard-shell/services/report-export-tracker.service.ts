import { HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, inject, Injectable, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { RegionalFormatService } from '../../../../../core/format/regional-format.service';
import { I18nPort } from '../../../../../core/i18n';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { CourseLookupService } from '../../../data-access/course-lookup.service';
import { backofficeErrorText } from '../../08-resilience-error-api/data-access/backoffice-error-text';

import { ExportService } from '../../../../../core/services/export.service';
import {
  isPlatformOnly,
  needsDefinition,
  ReportExportJob,
  ReportExportNotice,
  ReportExportRequest,
  reportExportFileName,
  reportExportFileStamp,
  reportExportLabelKey,
} from './report-export.models';
import { exportNoComputableMetricsMessage, exportNoDataMessage } from './report-export-no-data';
import { ExportFollowTimeoutError, ReportExportService } from './report-export.service';

/** Code of the backend when a report has no rows to export (422). */
const NO_DATA_CODE = 'BACKOFFICE_EXPORT_NO_DATA';

/** Code of the backend when none of the metrics of a report to run can be computed today (400). */
const NO_COMPUTABLE_METRICS_CODE = 'BACKOFFICE_REPORT_METRIC_REQUIRED';

/**
 * Exports requested in this session, followed until they end (HU09, 09-T2).
 * The backend has no listing endpoint, so the list lives only while the page
 * is open. Provided by the page that shows it, so leaving the page stops
 * every follow-up.
 */
@Injectable()
export class ReportExportTracker {
  private readonly api = inject(ReportExportService);
  private readonly files = inject(ExportService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  // Names the courses of the exports; the section that provides this tracker provides it too.
  private readonly courses = inject(CourseLookupService, { optional: true });

  /**
   * Last export that became ready, until it is downloaded or dismissed. The panel shows it as a
   * notice with its download link (#299), so the admin learns it is ready without watching the list.
   */
  readonly readyJob = signal<ReportExportJob | null>(null);

  /** Requested exports, newest first. */
  readonly jobs = signal<ReportExportJob[]>([]);

  /** Safe, client-generated notices for failed follow-up operations, keyed by job id. */
  readonly jobNotices = signal<ReadonlyMap<string, ReportExportNotice>>(new Map());

  /** True while an export request is being sent. */
  readonly submitting = signal(false);

  /** Id of the export being downloaded, to ignore a second click. */
  readonly downloadingJobId = signal<string | null>(null);

  /** Last error of a request or a download. */
  readonly error = signal<string | null>(null);

  /**
   * Requests an export and follows it until it ends; a second request while
   * one is being sent is ignored.
   *
   * @param request report type and, when it needs one, the course or the report to run
   */
  request(request: ReportExportRequest): void {
    if (this.submitting()) {
      return;
    }
    const hasCourse =
      !isPlatformOnly(request.exportType) &&
      Boolean(request.config?.courseId ?? request.courseId?.trim());
    this.error.set(null);
    this.submitting.set(true);
    this.api
      .request(request)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: job => {
          this.submitting.set(false);
          this.setJobNotice(job.jobId, null);
          this.jobs.update(jobs => [job, ...jobs]);
          this.follow(job.jobId);
        },
        error: error => {
          this.submitting.set(false);
          this.error.set(this.requestMessage(request, error, hasCourse));
        },
      });
  }

  /**
   * Downloads a completed export; an expired link marks the job as expired.
   *
   * @param job the export job
   */
  download(job: ReportExportJob): void {
    if (job.status !== 'COMPLETED' || this.downloadingJobId() !== null) {
      return;
    }
    this.error.set(null);
    this.downloadingJobId.set(job.jobId);
    this.api
      .download(job.jobId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: blob => {
          this.downloadingJobId.set(null);
          this.files.saveBlob(
            blob,
            reportExportFileName(job, this.courseNameOf(job.courseId), this.stampOf(job)),
          );
          if (this.readyJob()?.jobId === job.jobId) {
            this.readyJob.set(null);
          }
        },
        error: error => {
          this.downloadingJobId.set(null);
          if (statusOf(error) === 410) {
            this.replace({
              ...job,
              status: 'EXPIRED',
              errorMessage: this.i18n.t('admin.reportExport.errors.expired'),
            });
            this.setJobNotice(job.jobId, 'expired');
            if (this.readyJob()?.jobId === job.jobId) {
              this.readyJob.set(null);
            }
            return;
          }
          this.error.set(this.messageOf(error, Boolean(job.courseId)));
        },
      });
  }

  /**
   * Updates the job on screen with every state the backend reports.
   *
   * @param jobId the job id
   */
  private follow(jobId: string): void {
    this.api
      .track(jobId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: job => {
          const previous = this.jobs().find(current => current.jobId === job.jobId);
          this.replace(job);
          this.setJobNotice(job.jobId, null);
          if (previous?.status !== job.status) {
            this.announce(job);
          }
        },
        error: error => {
          const current = this.jobs().find(job => job.jobId === jobId);
          if (current) {
            this.setJobNotice(jobId, this.noticeOf(error, Boolean(current.courseId)));
            this.replace({
              ...current,
              errorMessage: this.messageOf(error, Boolean(current.courseId)),
            });
          }
        },
      });
  }

  /** Hides the ready notice without downloading. */
  dismissReady(): void {
    this.readyJob.set(null);
  }

  /**
   * Tells the admin that an export ended: a ready one also stays as a notice with its link.
   *
   * @param job the job that just changed state
   */
  private announce(job: ReportExportJob): void {
    const course =
      job.courseId === null
        ? this.i18n.t('admin.reportExport.wholePlatform')
        : (this.courseNameOf(job.courseId) ?? this.i18n.t('admin.reportExport.unnamedCourse'));
    const label = this.i18n.t(reportExportLabelKey(job.exportType));
    // The period report covers one organization, never «the whole platform»: its title says it.
    const name = job.exportType === 'ORGANIZATION_SUMMARY' ? label : `${label} (${course})`;
    if (job.status === 'COMPLETED') {
      this.readyJob.set(job);
      this.toast.success(
        this.i18n.t('admin.reportExport.toast.ready', { format: job.format }),
        name,
      );
    } else if (job.status === 'FAILED') {
      // The server's detail is technical and not translated: the admin gets the same plain message
      // as in the list, and the detail stays in the server log.
      this.toast.error(
        this.i18n.t('admin.reportExport.toast.failed', { format: job.format }),
        this.i18n.t(
          needsDefinition(job.exportType)
            ? 'admin.reportExport.failedDynamicDetail'
            : 'admin.reportExport.failedDetail',
        ),
      );
    }
  }

  // Name of the course when it is known; never its id.
  // The date and time of the export as the system settings write them (SYS-02 zone, SYS-03
  // pattern), safe for a file name. A job without a date is stamped with the moment of the download.
  private stampOf(job: ReportExportJob): string {
    return reportExportFileStamp(
      this.regional.dateTime(job.completedAt ?? job.createdAt ?? new Date()),
    );
  }

  private courseNameOf(courseId: string | null): string | undefined {
    return courseId === null ? undefined : this.courses?.names().get(courseId);
  }

  private replace(updated: ReportExportJob): void {
    this.jobs.update(jobs => jobs.map(job => (job.jobId === updated.jobId ? updated : job)));
  }

  private setJobNotice(jobId: string, notice: ReportExportNotice | null): void {
    this.jobNotices.update(current => {
      const next = new Map(current);
      if (notice) {
        next.set(jobId, notice);
      } else {
        next.delete(jobId);
      }
      return next;
    });
  }

  /**
   * Message of a failed request. A report the backend refuses to run (400, 422) says why in the
   * words of its error code, e.g. a period that is too long; every other failure keeps the generic
   * message of its status.
   *
   * @param request what was asked
   * @param error the thrown value
   * @param hasCourse whether the request targeted a specific course
   * @returns the message in the active language
   */
  private requestMessage(request: ReportExportRequest, error: unknown, hasCourse: boolean): string {
    const status = statusOf(error);
    // A report with no rows is refused when it is requested, so the person reads why before any file exists.
    if (error instanceof ApiError && error.code === NO_DATA_CODE) {
      return exportNoDataMessage(error, request.config, this.i18n);
    }
    // None of the metrics of the report can be computed: the answer names them, so the person reads which.
    if (
      error instanceof ApiError &&
      error.code === NO_COMPUTABLE_METRICS_CODE &&
      needsDefinition(request.exportType)
    ) {
      return exportNoComputableMetricsMessage(error, this.i18n);
    }
    if (needsDefinition(request.exportType) && (status === 400 || status === 422)) {
      return backofficeErrorText(error, this.i18n).message;
    }
    // The period report names why it was refused: another organization's courses (403
    // ORGANIZATION_MISMATCH), a period it cannot cover (400, 422) or the courses service down (503).
    if (
      request.exportType === 'ORGANIZATION_SUMMARY' &&
      (status === 400 || status === 403 || status === 422 || status === 503)
    ) {
      return backofficeErrorText(error, this.i18n).message;
    }
    return this.messageOf(error, hasCourse);
  }

  /**
   * Translated message of a failed request, chosen by HTTP status only: the backend's own text and
   * the status code are never shown. A 403 means the course is out of the caller's scope or the
   * caller lacks permissions for the report.
   *
   * @param error the thrown value
   * @param hasCourse whether the request targeted a specific course
   * @returns the message in the active language
   */
  private messageOf(error: unknown, hasCourse = true): string {
    return this.i18n.t(`admin.reportExport.errors.${this.noticeOf(error, hasCourse)}`);
  }

  private noticeOf(error: unknown, hasCourse = true): ReportExportNotice {
    if (error instanceof ExportFollowTimeoutError) {
      return 'stillRunning';
    }
    switch (statusOf(error)) {
      case 403:
        return hasCourse ? 'forbiddenCourse' : 'forbiddenReport';
      case 404:
        return 'notFound';
      default:
        return 'generic';
    }
  }
}

/**
 * HTTP status of a failed request. The auth interceptor turns a problem+json response into an
 * `ApiError` (status in its problem); any other failure reaches here as the raw `HttpErrorResponse`.
 */
function statusOf(error: unknown): number | null {
  if (error instanceof ApiError) {
    return error.problem.status;
  }
  return error instanceof HttpErrorResponse ? error.status : null;
}

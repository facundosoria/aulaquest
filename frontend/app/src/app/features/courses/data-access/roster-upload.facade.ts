import { inject, Injectable, signal } from '@angular/core';
import { Observable, catchError, finalize, map, of, tap } from 'rxjs';

import { I18nPort } from '../../../core/i18n';

import { CsvImportResult } from './csv-import.models';
import { ManualEnrollmentResult, RosterUploadOutcome } from './roster-upload.models';
import { RosterUploadError, RosterUploadService } from './roster-upload.service';

/**
 * State and commands of both roster upload channels.
 *
 * Owned by the page that opens the modal, so the presentational modal only
 * renders what it receives: the request, its busy flag, its error and its
 * result never live in `ui/`. The page provides this facade per instance, so
 * one screen never sees the previous screen's result.
 */
@Injectable()
export class RosterUploadFacade {
  private readonly uploadService = inject(RosterUploadService);
  private readonly i18n = inject(I18nPort);

  private manualRequestId = 0;
  private csvRequestId = 0;

  /** Whether a manual enrollment is in flight. */
  readonly isManualSubmitting = signal(false);

  /** Message to show when the manual enrollment failed. */
  readonly manualError = signal('');

  /** Confirmation to show when the manual enrollment succeeded or was a duplicate. */
  readonly manualSuccess = signal('');

  /**
   * Metrics of the last manual enrollment, kept so a duplicate can be told
   * apart from an actual alta: the backend answers 200 for both.
   */
  readonly manualResult = signal<ManualEnrollmentResult | null>(null);

  /** Whether a CSV import is in flight. */
  readonly isCsvSubmitting = signal(false);

  /** Message to show when the CSV import failed. */
  readonly csvError = signal('');

  /** Confirmation to show when the CSV import completed. */
  readonly csvSuccess = signal('');

  /**
   * Metrics of the last completed CSV import, shown in the summary modal.
   *
   * Stays null while idle so the summary never renders for the manual channel,
   * which has no processing metrics to report.
   */
  readonly csvSummary = signal<CsvImportResult | null>(null);

  /**
   * Enrolls one student by institutional email.
   *
   * The observable completes with the outcome the page needs to refresh the
   * roster, or `null` when the attempt failed: the failure is already shown by
   * the modal through {@link manualError} and the person never asked for a toast.
   */
  enrollManually(cohortId: string, email: string): Observable<RosterUploadOutcome | null> {
    if (this.isManualSubmitting()) return of(null);

    const requestId = ++this.manualRequestId;
    this.isManualSubmitting.set(true);
    this.manualError.set('');
    this.manualSuccess.set('');
    this.manualResult.set(null);

    return this.uploadService.enrollManually(cohortId, { institutionalEmail: email }).pipe(
      tap(result => {
        if (requestId !== this.manualRequestId) return;
        this.manualResult.set(result);
        this.manualSuccess.set(
          (result.duplicateCount ?? 0) > 0
            ? this.i18n.t('courses.rosterUpload.duplicate', { email })
            : this.i18n.t('courses.rosterUpload.added', { email }),
        );
      }),
      map((result): RosterUploadOutcome | null => {
        if (requestId !== this.manualRequestId) return null;
        return { channel: 'MANUAL', email, result };
      }),
      catchError(error => {
        if (requestId !== this.manualRequestId) return of(null);
        this.manualError.set(this.messageFor(error, 'courses.rosterErrors.addStudent'));
        return of(null);
      }),
      finalize(() => {
        if (requestId === this.manualRequestId) {
          this.isManualSubmitting.set(false);
        }
      }),
    );
  }

  /**
   * Imports a whole roster file for the cohort.
   *
   * Completes with the outcome the page needs to refresh the roster, or `null`
   * when the import failed and {@link csvError} already explains why.
   */
  importCsv(cohortId: string, file: File): Observable<RosterUploadOutcome | null> {
    if (this.isCsvSubmitting()) return of(null);

    const requestId = ++this.csvRequestId;
    this.isCsvSubmitting.set(true);
    this.csvError.set('');
    this.csvSuccess.set('');
    this.csvSummary.set(null);

    return this.uploadService.importCsv(cohortId, file).pipe(
      tap(result => {
        if (requestId !== this.csvRequestId) return;
        this.csvSummary.set(result);
        this.csvSuccess.set(
          this.i18n.t('courses.rosterUpload.processed', {
            processed: result.processedCount,
            added: result.addedCount,
          }),
        );
      }),
      map((result): RosterUploadOutcome | null => {
        if (requestId !== this.csvRequestId) return null;
        return { channel: 'CSV', result };
      }),
      catchError(error => {
        if (requestId !== this.csvRequestId) return of(null);
        this.csvError.set(this.messageFor(error, 'courses.rosterUpload.csvFailed'));
        return of(null);
      }),
      finalize(() => {
        if (requestId === this.csvRequestId) {
          this.isCsvSubmitting.set(false);
        }
      }),
    );
  }

  /** Dismisses the metrics summary without notifying the roster again. */
  clearCsvSummary(): void {
    this.csvSummary.set(null);
  }

  /**
   * Clears the CSV channel's feedback messages without touching the manual
   * channel, so a new file upload always starts from a clean state.
   */
  clearCsvMessages(): void {
    this.csvError.set('');
    this.csvSuccess.set('');
    this.csvSummary.set(null);
  }

  /** Returns both channels to their idle state, so a reopened modal starts clean. */
  reset(): void {
    this.manualRequestId++;
    this.csvRequestId++;
    this.isManualSubmitting.set(false);
    this.isCsvSubmitting.set(false);

    this.manualError.set('');
    this.manualSuccess.set('');
    this.manualResult.set(null);

    this.csvError.set('');
    this.csvSuccess.set('');
    this.csvSummary.set(null);
  }

  /**
   * Text of a failed request.
   *
   * The service already picked it from the error contract, so it is shown as
   * is; any other failure keeps the screen's own copy instead of a raw message.
   */
  private messageFor(error: unknown, fallbackKey: string): string {
    return error instanceof RosterUploadError ? error.message : this.i18n.t(fallbackKey);
  }
}

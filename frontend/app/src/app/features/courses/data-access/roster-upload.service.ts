import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of, throwError } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { I18nPort } from '../../../core/i18n';

import {
  CsvImportResult,
  CSV_IMPORT_ENDPOINT,
  normalizeCsvImportResult,
  RawStudentRosterUploadSummaryDto,
} from './csv-import.models';
import {
  MANUAL_DUPLICATE_MESSAGE,
  MANUAL_ENROLLMENT_ENDPOINT,
  ManualEnrollmentRequest,
  ManualEnrollmentResult,
  RawStudentRosterEntryDto,
} from './roster-upload.models';
import { courseErrorMessage, errorBody, errorCode, errorStatus } from './http-error.utils';

/** Upload failure whose `message` was picked from the dictionary, so screens can show it. */
export class RosterUploadError extends Error {}

/**
 * Turn a roster upload failure into a message the professor can act on, through the shared course
 * parser (`courseErrorMessage`). When the contract has nothing specific (field validation, a
 * service without `code`) the screen's own copy is used. The backend `detail`/`message` and the
 * HTTP status line are never shown.
 */
export function rosterUploadErrorMessage(
  error: unknown,
  i18n: I18nPort,
  fallbackKey: string,
): string {
  return courseErrorMessage(error, i18n, { fallbackKey });
}

/** Message carried by the backend error body, when it has one. Only compared, never shown. */
function backendMessageOf(error: unknown): string | undefined {
  const body = errorBody(error);
  // RFC 7807 Problem Details carry the reason in `detail`; legacy handlers use `message`.
  const detail = body?.['detail'];
  if (typeof detail === 'string' && detail) return detail;
  const message = body?.['message'];
  return typeof message === 'string' ? message : undefined;
}

/**
 * Whether the backend refused the request because the email was already listed.
 *
 * The manual alta answers 201 on success and 400 on a duplicate, so the plain
 * HTTP status cannot tell a duplicate from a malformed address: the backend
 * `code` does. Until every deployment sends it, the legacy message still tells
 * the duplicate apart; it is only compared, never shown.
 */
function isDuplicateError(error: unknown): boolean {
  if (errorCode(error) === 'COURSE_STUDENT_ALREADY_ENROLLED') return true;
  return errorStatus(error) === 400 && backendMessageOf(error) === MANUAL_DUPLICATE_MESSAGE;
}

/**
 * Builds the standard metrics for a single manual alta.
 *
 * The `student-roster/entries` endpoint answers with the stored entry rather
 * than a summary, so the counters are derived: one email was read and stored.
 */
function addedResult(): ManualEnrollmentResult {
  return {
    processedCount: 1,
    addedCount: 1,
    duplicateCount: 0,
    rejectedCount: 0,
    errors: [],
  };
}

/** Metrics for a duplicate: the email was read but nothing was written. */
function duplicateResult(): ManualEnrollmentResult {
  return {
    processedCount: 1,
    addedCount: 0,
    duplicateCount: 1,
    rejectedCount: 0,
    errors: [],
  };
}

/**
 * Data-access service for both roster upload channels.
 *
 * Manual and CSV enrollment differ only in the payload (JSON body vs multipart),
 * so both live here and the shared modal stays free of transport concerns.
 */
@Injectable({ providedIn: 'root' })
export class RosterUploadService {
  private readonly httpService = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  /**
   * Enrolls a single student by institutional email.
   *
   * The backend stores the entry and answers with it, so a success maps to
   * `addedCount: 1`. A duplicate answers 400 with the same message a duplicate
   * CSV row reports: it is normalized into a `duplicateCount` result so the
   * modal renders its "already listed" callout instead of an error.
   */
  enrollManually(
    cohortId: string,
    payload: ManualEnrollmentRequest,
  ): Observable<ManualEnrollmentResult> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    const endpoint = MANUAL_ENROLLMENT_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));
    return (
      this.httpService
        // The upload modal and the import page show every failure (and a duplicate is not one),
        // so no global toast.
        .post<RawStudentRosterEntryDto, ManualEnrollmentRequest>(endpoint, payload, {
          context: skipErrorToast(),
        })
        .pipe(
          map(() => addedResult()),
          catchError(error => {
            if (isDuplicateError(error)) {
              return of(duplicateResult());
            }
            return throwError(
              () =>
                new RosterUploadError(
                  rosterUploadErrorMessage(error, this.i18n, 'courses.rosterErrors.addStudent'),
                ),
            );
          }),
        )
    );
  }

  /**
   * Imports a completed CSV roster file for the cohort.
   *
   * The backend processes the file and answers 200 with the upload summary, but
   * the body is normalized here because a stripped or empty payload (a proxy, a
   * 204 from an intermediary) must still surface as a zeroed summary instead of
   * crashing the modal. The same normalizer is used by the standalone import
   * page, so both CSV entry points read the wire the same way.
   */
  importCsv(cohortId: string, file: File): Observable<CsvImportResult> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    const endpoint = CSV_IMPORT_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));
    const formData = new FormData();
    formData.append('file', file, file.name);
    // The upload modal and the import page show the failure, so no global toast.
    return this.httpService
      .post<RawStudentRosterUploadSummaryDto>(endpoint, formData, { context: skipErrorToast() })
      .pipe(
        map(raw => normalizeCsvImportResult(raw)),
        catchError(error =>
          throwError(
            () =>
              new RosterUploadError(
                rosterUploadErrorMessage(error, this.i18n, 'courses.rosterErrors.processCsv'),
              ),
          ),
        ),
      );
  }
}

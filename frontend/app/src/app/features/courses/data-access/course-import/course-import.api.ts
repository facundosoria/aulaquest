import { Injectable, inject } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { type Observable, catchError, map, of, switchMap, throwError } from 'rxjs';

import { HttpGenericService, errorBody, errorStatus, skipErrorToast } from '../../../../core/http';
import { pollUntil } from '../../../../core/http/polling';

import type {
  CourseImportCreateRequest,
  CourseImportDryRunResponse,
  CourseImportMissingStepsParams,
  CourseImportResponse,
  CourseImportStepUpdate,
  CourseImportViolation,
} from './course-import.api.models';

const COURSE_IMPORTS_PATH = '/course/course-imports';

/** Polling of the asynchronous course creation: one second, up to fifteen minutes (10m lease). */
const IMPORT_POLL_MS = 1000;
const IMPORT_MAX_POLLS = 900;
const IMPORT_TIMEOUT_MS = 900_000;

function isCreating(status: CourseImportResponse['status']): boolean {
  return status === 'QUEUED' || status === 'CREATING';
}

/**
 * Violations a problem carries in its `params` (the `COURSE_IMPORT_*` rejection of a document), or
 * null when the problem has none.
 * @param error the failed request
 * @returns the violations, possibly none, or null when the problem does not carry them
 */
function violationsOf(error: unknown): readonly CourseImportViolation[] | null {
  const params = errorBody(error)?.['params'];
  if (typeof params !== 'object' || params === null) return null;
  const violations = (params as Record<string, unknown>)['violations'];
  return Array.isArray(violations) ? (violations as CourseImportViolation[]) : null;
}

/**
 * Step keys a `complete` refused with 409 still misses, from the problem params
 * (`COURSE_IMPORT_STEPS_INCOMPLETE`). Empty when the answer carries none.
 * @param error the failed request
 * @returns the missing step keys
 */
export function missingStepsOf(error: unknown): readonly string[] {
  const params = errorBody(error)?.['params'];
  if (typeof params !== 'object' || params === null) return [];
  const missing = (params as Partial<CourseImportMissingStepsParams>).missing;
  return Array.isArray(missing)
    ? missing.filter((key): key is string => typeof key === 'string')
    : [];
}

/**
 * Courses endpoints of the course import. The orchestrator reports its own errors, so every request
 * skips the global error toast.
 */
@Injectable({ providedIn: 'root' })
export class CourseImportApi {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Creates the course atomically (subject, cohort, units, sections, LINK and VIDEO materials,
   * quizzes), or validates it when `dryRun` is set. A dry run answers the violations of a document
   * the server refuses (a 4xx with `params.violations`) as an answer, not as an error.
   * @param request the import body
   * @param options `dryRun: true` only validates and creates nothing
   * @returns the created import, or the validation result of a dry run
   */
  create(
    request: CourseImportCreateRequest,
    options?: { dryRun?: false },
  ): Observable<CourseImportResponse>;
  create(
    request: CourseImportCreateRequest,
    options: { dryRun: true },
  ): Observable<CourseImportDryRunResponse>;
  create(
    request: CourseImportCreateRequest,
    options?: { dryRun?: boolean },
  ): Observable<CourseImportResponse | CourseImportDryRunResponse> {
    if (options?.dryRun) {
      return this.httpService
        .post<CourseImportDryRunResponse>(COURSE_IMPORTS_PATH, request, {
          context: skipErrorToast(),
          params: { dryRun: 'true' },
        })
        .pipe(
          catchError((error: unknown) => {
            const violations = violationsOf(error);
            if (violations === null || errorStatus(error) === 0) return throwError(() => error);
            return of({ valid: false, violations });
          }),
        );
    }
    return this.httpService
      .post<CourseImportResponse>(COURSE_IMPORTS_PATH, request, {
        context: skipErrorToast(),
      })
      .pipe(switchMap(response => this.awaitCreated(response)));
  }

  /**
   * Waits for the asynchronous creation: the POST answers `QUEUED` and a worker creates the course.
   * A failed import becomes a 400 with its violations, so the modal explains it like a validation.
   */
  private awaitCreated(response: CourseImportResponse): Observable<CourseImportResponse> {
    if (response.status === 'FAILED') return this.failedImport(response);
    if (!isCreating(response.status)) return of(response);
    return pollUntil(
      () =>
        this.httpService.get<CourseImportResponse>(this.pathOf(response.importId), {
          context: skipErrorToast(),
        }),
      current => isCreating(current.status),
      {
        intervalMs: IMPORT_POLL_MS,
        maxPolls: IMPORT_MAX_POLLS,
        timeoutMs: IMPORT_TIMEOUT_MS,
        timeoutValue: () => response,
      },
    ).pipe(
      switchMap(current => {
        if (current.status === 'FAILED') return this.failedImport(current);
        if (isCreating(current.status)) {
          return throwError(
            () =>
              new HttpErrorResponse({
                status: 504,
                error: { code: 'COURSE_IMPORT_CREATION_TIMEOUT' },
              }),
          );
        }
        return of(current);
      }),
    );
  }

  /** A failed creation as the same error shape a rejected request uses. */
  private failedImport(response: CourseImportResponse): Observable<never> {
    return throwError(
      () =>
        new HttpErrorResponse({
          status: 400,
          error: {
            code: response.lastErrorCode ?? 'COURSE_IMPORT_INVALID',
            params: { violations: response.violations ?? [] },
          },
        }),
    );
  }

  /**
   * Reads an import, with the payload Courses stored for it. While the creation is still
   * `QUEUED`/`CREATING` it waits for the terminal state, so a resumed run gets the created course;
   * a `FAILED` creation throws with its code and violations.
   * @param importId the import UUID
   */
  get(importId: string): Observable<CourseImportResponse> {
    return this.httpService
      .get<CourseImportResponse>(this.pathOf(importId), {
        context: skipErrorToast(),
      })
      .pipe(switchMap(response => this.awaitCreated(response)));
  }

  /**
   * Imports of a cohort still open (`IN_PROGRESS` or `INCOMPLETE`), so the cohort page can offer to
   * resume them. Quiet by design: an endpoint that is not served (404, 405) or a failed read answers
   * an empty list, and no banner is shown.
   * @param cohortId the cohort the imports belong to
   * @returns the open imports, possibly none
   */
  findOpenByCohort(cohortId: string): Observable<CourseImportResponse[]> {
    return this.httpService
      .get<CourseImportResponse[]>(COURSE_IMPORTS_PATH, {
        params: { cohortId, status: 'IN_PROGRESS,INCOMPLETE' },
        context: skipErrorToast(),
      })
      .pipe(
        map(imports => (Array.isArray(imports) ? imports : [])),
        catchError(() => of([] as CourseImportResponse[])),
      );
  }

  /**
   * Records the outcome of one step. Only the steps Courses does not resolve by itself are recorded.
   * @param importId the import UUID
   * @param stepKey the step, e.g. `challenge:d1`
   * @param body the service, the new status, with the created resource or the error code
   */
  putStep(importId: string, stepKey: string, body: CourseImportStepUpdate): Observable<unknown> {
    return this.httpService.put<unknown, CourseImportStepUpdate>(
      `${this.pathOf(importId)}/steps/${encodeURIComponent(stepKey)}`,
      body,
      { context: skipErrorToast() },
    );
  }

  /**
   * Closes the import. Answered with 409 (`COURSE_IMPORT_STEPS_INCOMPLETE`, see `missingStepsOf`)
   * while steps are still open.
   * @param importId the import UUID
   */
  complete(importId: string): Observable<CourseImportResponse> {
    return this.httpService.post<CourseImportResponse, null>(
      `${this.pathOf(importId)}/complete`,
      null,
      { context: skipErrorToast() },
    );
  }

  private pathOf(importId: string): string {
    return `${COURSE_IMPORTS_PATH}/${encodeURIComponent(importId)}`;
  }
}

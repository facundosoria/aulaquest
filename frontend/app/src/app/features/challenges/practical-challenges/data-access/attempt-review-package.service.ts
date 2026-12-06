import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';

import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';
import {
  AttemptReviewPackage,
  AttemptReviewSession,
  AttemptReviewSessionStatus,
  parseAttemptReviewPackage,
  parseAttemptReviewSession,
  parseAttemptReviewSessionStatus,
} from './attempt-review-package.models';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/** Builds the endpoint that serves the review package of one attempt. */
export const attemptReviewPackageEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encodeURIComponent(attemptId)}/review-package`;

/** Builds the endpoint that opens a reviewed attempt in the desktop app. */
export const attemptReviewSessionEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encodeURIComponent(attemptId)}/review-sessions`;

/** Builds the endpoint that reads the live desktop review session of an attempt. */
export const attemptReviewSessionStatusEndpoint = (attemptId: string): string =>
  `${attemptReviewSessionEndpoint(attemptId)}/current`;

/** Builds the endpoint that extends the live desktop review by one step. */
export const attemptReviewSessionExtendEndpoint = (attemptId: string): string =>
  `${attemptReviewSessionEndpoint(attemptId)}/extend`;

/**
 * Failure of a review-session request. Carries the HTTP status and the problem details, so the
 * section explains it with the shared write-error copy and never with the backend message.
 */
export class AttemptReviewSessionError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'AttemptReviewSessionError';
  }
}

/**
 * Reads the teacher review package of an attempt and asks for the session that opens it in the
 * desktop app.
 *
 * The read is quiet (`skipErrorToast()`): the review section shows the failure in place, with its
 * own retry, so the global toast would tell the same failure twice. The resource stays disabled
 * while no attempt is selected. The session request is quiet for the same reason: the desktop
 * action shows its own failure with the reason the error carries.
 */
@Injectable({ providedIn: 'root' })
export class AttemptReviewPackageService {
  private readonly http = inject(HttpGenericService);

  getReviewSessionStatusResource(
    attemptId: () => string | null | undefined,
  ): HttpResourceRef<AttemptReviewSessionStatus | null | undefined> {
    return this.http.resource<AttemptReviewSessionStatus | null>(
      () => {
        const id = attemptId()?.trim();
        return id
          ? { url: attemptReviewSessionStatusEndpoint(id), context: skipErrorToast() }
          : undefined;
      },
      { parse: parseAttemptReviewSessionStatus },
    );
  }

  getReviewPackageResource(
    attemptId: () => string | null | undefined,
  ): HttpResourceRef<AttemptReviewPackage | null | undefined> {
    return this.http.resource<AttemptReviewPackage | null>(
      () => {
        const id = attemptId()?.trim();
        return id
          ? { url: attemptReviewPackageEndpoint(id), context: skipErrorToast() }
          : undefined;
      },
      { parse: parseAttemptReviewPackage },
    );
  }

  /**
   * Extends the live desktop review of an attempt by one configured step, only inside its last
   * minutes and never beyond its maximum duration.
   * @param attemptId attempt whose review is live
   * @returns the new status of the review token
   */
  extendReviewSession(attemptId: string): Observable<AttemptReviewSessionStatus> {
    const path = attemptReviewSessionExtendEndpoint(attemptId);
    const operation = `POST ${path}`;
    return this.http.post<unknown>(path, {}, { context: skipErrorToast() }).pipe(
      catchError(error =>
        throwError(() =>
          toWriteHttpError(
            error,
            operation,
            (status, message, details) => new AttemptReviewSessionError(status, message, details),
          ),
        ),
      ),
      map(body => {
        const status = parseAttemptReviewSessionStatus(body);
        if (!status) {
          throw new WriteHttpResponseError('invalid-json', operation);
        }
        return status;
      }),
    );
  }

  /**
   * Requests a one-time code that opens the frozen submission in the desktop assessment app. A new
   * code invalidates the previous one of the same attempt.
   * @param attemptId attempt to open
   * @returns the code, its expiry, the launch link and an optional download link
   */
  createReviewSession(attemptId: string): Observable<AttemptReviewSession> {
    const path = attemptReviewSessionEndpoint(attemptId);
    const operation = `POST ${path}`;
    return this.http.post<unknown>(path, {}, { context: skipErrorToast() }).pipe(
      catchError(error =>
        throwError(() =>
          toWriteHttpError(
            error,
            operation,
            (status, message, details) => new AttemptReviewSessionError(status, message, details),
          ),
        ),
      ),
      map(body => {
        const session = parseAttemptReviewSession(body);
        if (!session) {
          throw new WriteHttpResponseError('invalid-json', operation);
        }
        return session;
      }),
    );
  }
}

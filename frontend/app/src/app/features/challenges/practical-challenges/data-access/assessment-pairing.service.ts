import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';

import { AssessmentSessionStatus, PairingCode } from './assessment-pairing.models';
import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/**
 * Builds the endpoint that issues a one-time pairing code for an attempt (SES-001).
 * @param attemptId attempt identifier
 * @returns the pairing codes endpoint
 */
export const pairingCodesEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/pairing-codes`;

/**
 * Builds the endpoint that reads the desktop session status of an attempt (SWF-005).
 * @param attemptId attempt identifier
 * @returns the session status endpoint
 */
export const sessionStatusEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${encodeURIComponent(attemptId)}/session-status`;

/**
 * Failure of a pairing call. Carries the HTTP status and the problem type, so the page explains
 * it by `type` (CON-600) and never by the backend's message.
 */
export class AssessmentPairingError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'AssessmentPairingError';
  }
}

/**
 * Pairing between the web and the desktop assessment app (el equipo del módulo-HU-57, SWF-003 to SWF-005):
 * requests the one-time code of an attempt and reads the status of its desktop session. The
 * student identity comes from the session cookie through the gateway; nothing here sends it.
 */
@Injectable({ providedIn: 'root' })
export class AssessmentPairingService {
  private readonly httpService = inject(HttpGenericService);
  /** Optional so a screen without i18n still pairs; the backend then answers in English. */
  private readonly i18n = inject(I18nPort, { optional: true });

  /**
   * Requests a new pairing code for the attempt. A new code invalidates the previous one. Its
   * failure is not toasted: the launch page explains it in its own callout (with the wait of a
   * rate limit).
   * The one-line commands it answers carry the active language, so the launcher and the installer
   * speak the language of the page.
   * @param attemptId attempt identifier
   * @returns the code, its expiry and the launch link
   */
  requestCode(attemptId: string, runtime?: 'container' | 'vm'): Observable<PairingCode> {
    const path = pairingCodesEndpoint(attemptId);
    const lang = this.i18n?.lang();
    const params = { ...(runtime ? { runtime } : {}), ...(lang ? { lang } : {}) };
    return this.httpService
      .post<PairingCode>(
        path,
        {},
        {
          context: skipErrorToast(),
          ...(Object.keys(params).length > 0 ? { params } : {}),
        },
      )
      .pipe(
        catchError(error => throwError(() => this.toError(error, `POST ${path}`))),
        map(code => {
          if (!code?.code || !code.expiresAt || !code.launchUri) {
            throw new WriteHttpResponseError('empty-body', `POST ${path}`);
          }
          return code;
        }),
      );
  }

  /**
   * Desktop session status of an attempt, as a resource. It reads again whenever the attempt
   * changes, and `reload()` reads it again on demand, cancelling a read still in flight. It must
   * be created in an injection context, like any `httpResource`. It is a poll the student did
   * not ask for, so its failure is not toasted: the page keeps the last known status and says it
   * could not refresh it.
   * @param attemptId attempt to read, or undefined to read nothing
   * @returns the status resource; a failed read leaves it in the error state
   */
  sessionStatusResource(
    attemptId: () => string | undefined,
  ): HttpResourceRef<AssessmentSessionStatus | undefined> {
    return this.httpService.resource<AssessmentSessionStatus>(() => {
      const id = attemptId();
      return id === undefined
        ? undefined
        : { url: sessionStatusEndpoint(id), context: skipErrorToast() };
    });
  }

  private toError(
    error: unknown,
    operation: string,
  ): AssessmentPairingError | WriteHttpResponseError {
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new AssessmentPairingError(status, message, details),
    );
  }
}

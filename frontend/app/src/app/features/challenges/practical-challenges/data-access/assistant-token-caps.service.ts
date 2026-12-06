import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { AssistantTokenCaps, AssistantTokenCapsRequest } from './assistant-token-caps.models';
import { challengeEndpoint } from './practical-challenges.service';
import { WriteHttpError, WriteHttpResponseError, toWriteHttpError } from './write-http-error';

/** @returns the assistant token caps of a challenge */
export const assistantTokenCapsEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/assistant-token-caps`;

/** The section explains its own failures, so the global toast stays off. */
const silent = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Token caps of the assistant per challenge, in tokens. Frozen into each attempt when it opens, so
 * saving never touches attempts already running.
 */
@Injectable({ providedIn: 'root' })
export class AssistantTokenCapsService {
  private readonly http = inject(HttpGenericService);

  /** @param challengeId selected challenge, or undefined while none is */
  caps(challengeId: () => string | undefined): HttpResourceRef<AssistantTokenCaps | undefined> {
    return this.http.resource<AssistantTokenCaps>(() => {
      const id = challengeId();
      return id ? { url: assistantTokenCapsEndpoint(id), context: silent() } : undefined;
    });
  }

  /**
   * Replaces the three caps.
   * @param challengeId owning challenge
   * @param request the three values, `null` for no cap
   * @returns the stored caps
   */
  save(challengeId: string, request: AssistantTokenCapsRequest): Observable<AssistantTokenCaps> {
    const path = assistantTokenCapsEndpoint(challengeId);
    const operation = `PUT ${path}`;
    return this.http.put<AssistantTokenCaps>(path, request, { context: silent() }).pipe(
      catchError(error =>
        throwError(() =>
          toWriteHttpError(
            error,
            operation,
            (status, message, details) =>
              new AssistantTokenCapsWriteError(status, message, details),
          ),
        ),
      ),
      map(value => {
        if (value === null || value === undefined) {
          throw new WriteHttpResponseError('empty-body', operation);
        }
        return value;
      }),
    );
  }
}

/** Failure of the caps request; carries the HTTP status the section branches on. */
export class AssistantTokenCapsWriteError extends WriteHttpError {
  constructor(
    status: number,
    message: string,
    details?: ConstructorParameters<typeof WriteHttpError>[2],
  ) {
    super(status, message, details);
    this.name = 'AssistantTokenCapsWriteError';
  }
}

import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { AssistantUsageBudget, AssistantUsageBudgetRequest } from './assistant-usage-budget.models';
import { challengeEndpoint } from './practical-challenges.service';
import { WriteHttpError, WriteHttpResponseError, toWriteHttpError } from './write-http-error';

/** @returns the assistant turn budget of a challenge */
export const assistantUsageBudgetEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/assistant-usage-budget`;

/** The section explains its own failures, so the global toast stays off. */
const silent = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Turn budget of the assistant per challenge, counted per attempt. Frozen into each attempt
 * when it opens, so saving never touches attempts already running.
 */
@Injectable({ providedIn: 'root' })
export class AssistantUsageBudgetService {
  private readonly http = inject(HttpGenericService);

  /** @param challengeId selected challenge, or undefined while none is */
  budget(challengeId: () => string | undefined): HttpResourceRef<AssistantUsageBudget | undefined> {
    return this.http.resource<AssistantUsageBudget>(() => {
      const id = challengeId();
      return id ? { url: assistantUsageBudgetEndpoint(id), context: silent() } : undefined;
    });
  }

  /**
   * Replaces the budget.
   * @param challengeId owning challenge
   * @param request the turns, `null` for unlimited
   * @returns the stored budget
   */
  save(
    challengeId: string,
    request: AssistantUsageBudgetRequest,
  ): Observable<AssistantUsageBudget> {
    const path = assistantUsageBudgetEndpoint(challengeId);
    const operation = `PUT ${path}`;
    return this.http.put<AssistantUsageBudget>(path, request, { context: silent() }).pipe(
      catchError(error =>
        throwError(() =>
          toWriteHttpError(
            error,
            operation,
            (status, message, details) =>
              new AssistantUsageBudgetWriteError(status, message, details),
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

/** Failure of the budget request; carries the HTTP status the section branches on. */
export class AssistantUsageBudgetWriteError extends WriteHttpError {
  constructor(
    status: number,
    message: string,
    details?: ConstructorParameters<typeof WriteHttpError>[2],
  ) {
    super(status, message, details);
    this.name = 'AssistantUsageBudgetWriteError';
  }
}

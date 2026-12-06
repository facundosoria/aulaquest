import { inject, Injectable } from '@angular/core';

import { catchError, concatMap, from, last, map, Observable, of, takeWhile, timer } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { skipCaseConversion } from '../../../core/interceptors/case-converter.interceptor';
import { httpStatusOf } from '../../../core/models/problem-details.model';

import {
  AttemptLifeOutcomeDto,
  AttemptLifeOutcomeState,
  parseAttemptLifeOutcome,
} from './attempt-life-outcome.models';

/**
 * Waits before each read of the outcome. The first one is zero, so a settled attempt answers at
 * once; the rest cover a slow Accounting closure without making the student reload the page.
 */
export const LIFE_OUTCOME_RETRY_MS: readonly number[] = [0, 500, 1000, 1500, 2000, 3000];

export interface ResolveAttemptLifeOutcomeOptions {
  readonly expectedRevision?: number | null;
  /**
   * Waits before each read, in order. The first entry is normally `0`, so a settled attempt
   * answers at once; with an empty list the endpoint is asked only once.
   */
  readonly retryDelaysMs?: readonly number[];
}

/**
 * For lists that read many attempts at once: a single read per attempt, no polling. Retrying is
 * left to the attempt detail page so a long list never fans out into dozens of repeated requests.
 */
export const LIST_LIFE_OUTCOME_OPTIONS: ResolveAttemptLifeOutcomeOptions = { retryDelaysMs: [] };

function mapTransportFailure(error: unknown): AttemptLifeOutcomeState {
  const status = httpStatusOf(error);
  if (status === 404) {
    return { kind: 'unavailable', reason: 'not-found', retryable: true };
  }
  if (status === 401 || status === 403) {
    return { kind: 'unavailable', reason: 'forbidden', retryable: false };
  }
  if (status === 501) {
    return { kind: 'unavailable', reason: 'unimplemented', retryable: true };
  }
  return { kind: 'error', statusCode: status, retryable: true };
}

function shouldKeepPolling(state: AttemptLifeOutcomeState): boolean {
  if (state.kind === 'stale-revision') return true;
  return (
    state.kind === 'pending' &&
    (state.pendingReason === null || state.pendingReason === 'NOT_SETTLED')
  );
}

@Injectable({ providedIn: 'root' })
export class AttemptLifeOutcomeService {
  private readonly http = inject(HttpGenericService, { optional: true });

  hasTransport(): boolean {
    return this.http !== null;
  }

  readOnce(
    attemptId: string,
    options: ResolveAttemptLifeOutcomeOptions = {},
  ): Observable<AttemptLifeOutcomeState> {
    const trimmedId = attemptId.trim();
    if (!trimmedId) {
      return of({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
    }
    if (!this.http) {
      return of({ kind: 'unavailable', reason: 'unimplemented', retryable: true });
    }

    const endpoint = `/engine-challenge/attempts/${encodeURIComponent(trimmedId)}/life-outcome`;
    return this.http
      .get<AttemptLifeOutcomeDto>(endpoint, {
        context: skipErrorToast(skipCaseConversion()), // error-toast-exempt: caller renders life-outcome status or recoverable retry state
      })
      .pipe(
        map(dto =>
          parseAttemptLifeOutcome(dto, {
            expectedAttemptId: trimmedId,
            expectedRevision: options.expectedRevision ?? null,
          }),
        ),
        catchError((error: unknown) => of(mapTransportFailure(error))),
      );
  }

  resolve(
    attemptId: string,
    options: ResolveAttemptLifeOutcomeOptions = {},
  ): Observable<AttemptLifeOutcomeState> {
    const delays = options.retryDelaysMs ?? LIFE_OUTCOME_RETRY_MS;
    if (delays.length === 0) {
      return this.readOnce(attemptId, options);
    }

    return from(delays).pipe(
      concatMap(delayMs =>
        (delayMs > 0 ? timer(delayMs) : of(0)).pipe(
          concatMap(() => this.readOnce(attemptId, options)),
        ),
      ),
      takeWhile(state => shouldKeepPolling(state), true),
      last(),
      map(finalState => {
        if (
          finalState.kind === 'pending' &&
          (finalState.pendingReason === null || finalState.pendingReason === 'NOT_SETTLED')
        ) {
          return { kind: 'timeout', retryable: true } satisfies AttemptLifeOutcomeState;
        }
        return finalState;
      }),
    );
  }
}
